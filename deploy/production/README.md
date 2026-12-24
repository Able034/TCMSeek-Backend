# TCMSeek production deployment

This directory contains the application-only deployment definition. MySQL, Redis, Neo4j, Nacos, PostgreSQL and RabbitMQ remain on their existing hosts and are not migrated by this Compose file.

## Server bootstrap

Create `/opt/tcmseek/production` on the server and copy `compose.yml` plus a private `images.env` there. Keep the service configuration files under `admin/`, `ai/`, `gateway/` and `agent/`. Copy `images.env.example` as a starting point, then replace the image tags with immutable commit SHAs. Never commit the real file or production configuration.

The Java services use host networking to preserve current localhost and Nacos semantics. Set `AI_PORT` and `AGENT_PORT` explicitly because older production installations used overlapping defaults. The example uses `8078` for AI and `8088` for the legacy Agent compatibility service.

## GitHub Actions secrets

Configure these repository secrets in both repositories.

- `TCMSEEK_DEPLOY_HOST`
- `TCMSEEK_DEPLOY_USER`
- `TCMSEEK_DEPLOY_SSH_KEY`
- `TCMSEEK_DEPLOY_KNOWN_HOSTS`

The Actions jobs only receive SSH credentials and the GitHub token used for GHCR. On the server, log in once with a dedicated package-read token using `docker login ghcr.io` and keep Docker credentials root-readable only. Application keys stay in the server-side env files and are never printed by the scripts.

## Deployment behavior

A push to `main` builds a SHA-tagged image, pushes it to GHCR, uploads the deployment helper, and updates only the relevant tag in `images.env`. A lock file prevents frontend and backend updates from racing. The helper backs up the Compose file, image manifest, Nginx configuration and existing Java jar inventory before pulling and starting containers. Health checks and smoke checks must pass before the deployment is considered successful. On failure, the previous image manifest is restored and the previous containers are started again.

The existing Nginx configuration is backed up. Switching its page location from `/usr/local/nginx/html` to `http://127.0.0.1:3000` is deliberately left as a reviewed server change because the current Nginx include layout must be confirmed first. The frontend container is ready and exposes `/healthz` on the loopback port.

## Production checks and recovery

The web module compiles to Java 11 bytecode. Use Java 17 for the admin build and runtime, including on hosts where the parent POM still targets Java 8. All four services use the same release tag. The running application versions in their POMs may differ.

Install the scripts in this directory and the frontend helpers under `/opt/tcmseek/production` with mode 0750. The production manifest and service env files should have mode 0600. Keep the external Spring configuration files and credentials on the host. Check the three admin storage paths in Compose against the existing deployment. The gateway allows the production origin by default. Override `TCM_ALLOWED_ORIGIN` only for explicit trusted origins.

The AI service reads the existing Redis credential through `AI_REDIS_PASSWORD`. For deployments with a small input window, set `TCMSEEK_AI_TCMREASON_CONTEXTMAXCHARS` in the server-only AI env file. The production test uses 550 characters for the prompt, recent messages and formatting allowance. The latest question and system prompt are preserved even if they alone exceed the limit. The cap only affects general chat. It does not truncate stored history.

Run both checks in the production directory after deployment.

```sh
./smoke.sh backend
./smoke.sh frontend
```

Run `./rollback.sh <backend-sha>` or `./rollback-frontend.sh <frontend-sha>` to restore published images. For a server-local test build use `TCMSEEK_SKIP_PULL=1` with the complete 64-character local release tag. Local test images built from legacy Jars can contain embedded configuration and must stay on the server. Never push them to a registry.

The backend backup requires the existing Linux host paths, Python with PyYAML, mysqldump, the rdkit-db PostgreSQL container and the neo4j container. Keep backups private and monitor disk use. The Neo4j files are online logical exports of nodes, edges, indexes and constraints. They do not constitute an atomic offline database dump. Validate restores separately.

The legacy Agent integration test uses a populated test graph only when `TCMSEEK_TEST_NEO4J_URI`, `TCMSEEK_TEST_NEO4J_USER` and `TCMSEEK_TEST_NEO4J_PASSWORD` are configured. Never use the production password in CI.
