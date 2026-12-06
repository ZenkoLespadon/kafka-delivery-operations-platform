# OSRM data

The default Compose stack automatically downloads and prepares routing data in the `osrm-data` Docker volume. Run `docker compose up -d`; no manual setup is required.

`osrm-download` downloads the extract to a temporary file before renaming it. `osrm-init` runs extraction, partitioning and customization with two processing threads and writes a completion marker only after success. `osrm` mounts the result read-only, and the backend waits for its health check.

Follow progress with `docker compose logs -f osrm-download osrm-init osrm`. The first preparation may take several minutes. Subsequent starts reuse it. `docker compose down` retains data; `docker compose down -v` deletes it.

Interrupted downloads are retried up to six times, resuming the partial file when supported by the server. If all attempts fail, the partial file remains in the volume so the next `docker compose up -d` can resume it.

The following optional scripts prepare host files for manual setups, independently of the default Compose volume:

```text
infra/osrm/data/toulouse.osrm
```

Prepare data from a Midi-Pyrenees `.osm.pbf` extract:

```bash
./scripts/setup-osrm.sh
```

On Windows PowerShell:

```powershell
.\scripts\setup-osrm.ps1
```

Then start the stack with OSRM:

```bash
docker compose up -d --build
```

If automatic preparation fails, inspect `docker compose logs osrm-download osrm-init osrm`, fix the reported cause and rerun Compose. The delivery simulator waits for routing to be healthy. When OSRM is enabled, failed requests leave parcels queued for retry without blocking the GPS loop or replacing their routes with straight lines.
