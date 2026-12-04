package com.tcmseek.ai.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ModelReplyFilterTest {

    @Test
    void removesModelGeneratedDownloadInstructions() {
        assertThat(ModelReplyFilter.removeExportNotice("保留这部分。完整明细可点击下载完整结果查看。"))
                .isEqualTo("保留这部分。");
        assertThat(ModelReplyFilter.removeExportNotice("回答已压缩，完整明细请通过 CSV 下载。"))
                .isEqualTo("回答已压缩，");
        assertThat(ModelReplyFilter.removeExportNotice("[下载 CSV](/api/ai/exports/test)"))
                .isEmpty();
    }

    @Test
    void removesInternalTagsSplitAcrossStreamChunks() {
        ModelReplyFilter filter = new ModelReplyFilter();
        assertThat(filter.append("<con")).isEmpty();
        assertThat(filter.append("text>internal</con")).isEmpty();
        assertThat(filter.append("text>我查一下。<tool_")).isEqualTo("我查一下。");
        assertThat(filter.append("call>{\"name\":\"findHerbTargets\"}")).isEmpty();
        assertThat(filter.append("</tool_call>")).isEmpty();
        assertThat(filter.answer("我查一下。")).isEmpty();
    }

    @Test
    void cleansStoredAnswersAndKeepsNormalMarkdown() {
        assertThat(ModelReplyFilter.clean("<context>private context</context>**回答** A < B"))
                .isEqualTo("**回答** A < B");
        assertThat(ModelReplyFilter.clean("我查询一下。<TOOL_CALL>unfinished"))
                .isEmpty();
    }
}
