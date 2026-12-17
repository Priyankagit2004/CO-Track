# Run CO-Track with Docker

This Compose configuration builds the Java 21 backend and the React frontend, and starts a dedicated MySQL 8.4 database. Only the Nginx port is bound to your computer, on loopback. The API and database have no host port. Nginx sends `/api` traffic to the backend, so the browser and API use the same origin.

## Local test

1. Start Docker Desktop in Linux container mode. In the project folder, run `docker compose version` to check that Compose v2 is available.
2. In Windows Command Prompt run `copy .env.example .env` (on macOS/Linux: `cp .env.example .env`). Open `.env`, choose three distinct strong passwords and keep it private. The bootstrap admin password needs at least 12 characters; keep the chosen email for sign-in.
3. From the project folder, run:
   ```
   docker compose config --quiet
   docker compose up --build -d
   docker compose logs -f api
   ```
4. Wait for `Started CoTrackApplication`. Use Ctrl+C to stop following logs without stopping the services. Open <http://localhost:8088> and sign in with the values you set for `COTRACK_ADMIN_EMAIL` and `COTRACK_ADMIN_PASSWORD`.

Use a fresh instance and synthetic student records first. The database volume is persistent. Run `docker compose down` to stop without deleting it. Do not run `docker compose down -v` unless you deliberately want to delete the database.

If port 8088 is busy, set both `COTRACK_PORT` and `COTRACK_ORIGIN` to the new local port before starting, and use that URL. Use `docker compose ps` and `docker compose logs db api web` to troubleshoot. Running this alongside the standalone setup is fine as long as you use port 8088 for Docker.

## College server

Use a host reverse proxy with a valid TLS certificate to expose the application over HTTPS. Proxy to `http://127.0.0.1:8088`, preserve the public Host header, replace incoming `X-Forwarded-Proto` with `https`, and redirect plaintext HTTP to HTTPS at the edge. Set `COTRACK_ORIGIN` to the public HTTPS origin (no path or trailing slash) and `COTRACK_SECURE_COOKIE=true` before starting. Do not publish the MySQL or API ports. Keep the listener private even if you change the local port.

The MySQL image's initialization variables and the app's first admin settings are for initial setup. Updating those values in `.env` does not rotate existing credentials. Rotate active credentials via authorized admin and database procedures, then update the app's configuration as needed. Secure the environment file and restrict Docker administrator access. Back up the database, test restoring it, and validate upgrading from a copy of your college database before pointing this build at live student data.
