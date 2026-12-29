# Local measurement snapshot

Measured on one local Docker Desktop run on 2026-12-28, after the auth and supplier slices. These are single observations, not load or capacity benchmarks.

| Metric | Observation | Method |
| --- | --- | --- |
| API startup | 2.544 s | Spring Boot startup log after container recreation |
| API memory | 367.8 MiB | `docker stats --no-stream` at idle |
| Local health response | 4.797 ms | One `curl` request to `/actuator/health` |
| Frontend JavaScript bundle | 121.60 kB, 43.03 kB gzip | Vite production build |
| Frontend CSS bundle | 5.07 kB, 1.78 kB gzip | Vite production build |

Peak memory, authenticated API latency distribution, database plans, document throughput, AI latency, and event processing have not been measured. A free hosting memory limit cannot be considered verified from this snapshot.
