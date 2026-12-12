package com.tcmseek.ai.research;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;

import static com.tcmseek.ai.research.ResearchModels.*;

@Component
class ResearchWorker {

    private static final Logger log = LoggerFactory.getLogger(ResearchWorker.class);
    private final ResearchRepository repository;
    private final ComAiClient client;
    private final ExecutorService executor;
    private final Semaphore slots = new Semaphore(ResearchConfiguration.WORKERS);

    ResearchWorker(ResearchRepository repository, ComAiClient client,
                   @Qualifier("researchWorkerExecutor") ExecutorService executor) {
        this.repository = repository;
        this.client = client;
        this.executor = executor;
    }

    @Scheduled(fixedDelay = 1000)
    void schedule() {
        if (!client.configured()) {
            return;
        }
        int available = slots.availablePermits();
        for (int index = 0; index < available && slots.tryAcquire(); index++) {
            Job job = null;
            try {
                job = repository.claim();
                if (job == null) {
                    return;
                }
                Job work = job;
                executor.execute(() -> {
                    try {
                        process(work);
                    } catch (RuntimeException error) {
                        log.warn("Research run {} could not be processed", work.run().id(), error);
                    } finally {
                        slots.release();
                    }
                });
            } catch (RuntimeException error) {
                if (job != null) {
                    slots.release();
                }
                throw error;
            } finally {
                if (job == null) {
                    slots.release();
                }
            }
        }
    }

    private void process(Job job) {
        ResearchProgress progress = new ResearchProgress(job);
        int failureCount = 0;
        int delay = 1;
        try {
            synchronize(job, progress);
            if (progress.snapshot().state().equals("waiting_approval")) {
                delay = 8;
            }
        } catch (IOException error) {
            failureCount = job.failureCount() + 1;
            delay = Math.min(60, 2 << Math.min(failureCount, 5));
            if ((error instanceof ComAiClient.RemoteException remote && !remote.canRetry())
                    || (job.remoteRunId() == null && failureCount >= 6)) {
                progress.fail("agent_request_failed");
                repository.save(job, progress.snapshot(), progress.cursor());
            }
            log.info("ComAI request for run {} needs attention ({})",
                    job.run().id(), error.getClass().getSimpleName());
        } finally {
            repository.release(job, delay, failureCount);
        }
    }

    private void synchronize(Job job, ResearchProgress progress) throws IOException {
        String remoteRunId = job.remoteRunId();
        if (remoteRunId == null) {
            String conversationId = job.remoteConversationId();
            if (conversationId == null) {
                conversationId = client.createConversation(job.agent());
                repository.bindConversation(job, conversationId);
            }
            List<String> fileIds = uploadFiles(job);
            JsonNode response = client.createRun(job.run().id(), job.agent(), conversationId, job.input(), fileIds);
            remoteRunId = ComAiClient.requiredId(response);
            repository.bindRun(job, remoteRunId);
            // Read the event replay even when an immediate run response is already terminal.
            if (!isTerminal(response.path("state").asText(""))) {
                progress.acceptRun(response);
                repository.save(job, progress.snapshot(), progress.cursor());
            }
        }
        IOException streamError = null;
        try {
            client.readEvents(remoteRunId, progress.cursor(), event -> {
                progress.accept(event);
                repository.save(job, progress.snapshot(), progress.cursor());
                return !progress.terminal() && !progress.snapshot().state().equals("waiting_approval");
            });
        } catch (SocketTimeoutException ignored) {
            // A quiet stream is reconciled with the run snapshot below.
        } catch (IOException error) {
            streamError = error;
        }
        if (!progress.terminal()) {
            Run previous = progress.snapshot();
            progress.acceptRun(client.getRun(remoteRunId));
            if (!progress.snapshot().equals(previous)) {
                repository.save(job, progress.snapshot(), progress.cursor());
            }
        }
        if (streamError != null && !progress.terminal()) {
            throw streamError;
        }
    }

    private List<String> uploadFiles(Job job) throws IOException {
        List<String> ids = new ArrayList<>();
        for (PendingAttachment file : repository.pendingAttachments(job.run().id())) {
            String remoteId = file.remoteId();
            if (remoteId == null) {
                remoteId = client.upload(file.name(), file.content());
                repository.bindAttachment(job, file.position(), remoteId);
            }
            ids.add(remoteId);
        }
        return ids;
    }
}
