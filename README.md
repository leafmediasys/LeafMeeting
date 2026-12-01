# Leaf Meeting

Leaf Meeting is a Spring Boot application for hosting and managing real-time meetings. It provides user authentication, meeting and participant management, invitations, chat, notifications, and a browser-based meeting interface. It uses [Leaf SFU](../sfu/README.md) for WebRTC audio/video transport.

> **Project status:** This project is evolving and is not production-ready by default. Review the architecture and deployment guides, especially the security and Leaf SFU limitations, before exposing an instance to users.

## Features

- User registration, login, JWT authentication, and optional email verification.
- Meeting creation, scheduling, invitations, participant admission, and meeting history.
- Real-time meeting events, chat, notifications, and presence over WebSocket/STOMP.
- WebRTC signaling and media integration with Leaf SFU.
- MySQL persistence for relational application data and MongoDB for document-oriented data.
- Recording-related workflows and local storage configuration.

## Architecture and deployment

- [Architecture](docs/architecture.md) — application components, data stores, meeting flow, and how Meet uses Leaf SFU.
- [Deployment](docs/deployment.md) — requirements, build/run guidance, SFU connectivity, networking, configuration, and security considerations.

Meet and Leaf SFU are separate applications and should be configured and run as separate services. Meet uses Leaf SFU's HTTP API for room and peer lifecycle and proxies browser signaling through `/api/v1/sfu/**`. WebRTC media travels directly between browsers and the SFU media transport; it does not pass through Meet.

## Requirements

- Java 21.
- MySQL.
- MongoDB.
- A Leaf SFU instance for audio/video meetings.
- SMTP service if email delivery or email verification is enabled.
- Browsers that can reach the SFU's advertised media address and configured media port.

## Build and run

From the Meet project directory:

```powershell
.\mvnw.cmd test
.\mvnw.cmd package
java -jar target\leaf-meeting-0.0.1-SNAPSHOT.war
```

Configure MySQL, MongoDB, and Leaf SFU before starting the application. By default, Meet listens on port `8443` with SSL enabled. Set up a suitable keystore/certificate for your environment, or explicitly configure SSL for local development. See [Deployment](docs/deployment.md) for details.

## Leaf SFU connection

Meet's `SFU_SERVICE_URL` must point to the SFU HTTP API as reachable from the Meet server. For local development on the same host, an example is:

```powershell
$env:SFU_SERVICE_URL = "http://127.0.0.1:445"
```

The browser uses Meet's same-origin proxy for SFU HTTP signaling. However, the browser connects directly to the SFU for WebRTC media. Configure the SFU's advertised media address so it is reachable from each participant; loopback addresses work only when the browser and SFU share the host.

For SFU installation, ports, media networking, and current multi-node limitations, consult the [Leaf SFU README](../sfu/README.md) and its [deployment guide](../sfu/docs/deployment.md).

## Configuration

Runtime defaults and supported environment-variable overrides are defined in `src/main/resources/application.properties`.

| Variable | Purpose |
|---|---|
| `MEET_PORT` | Meet HTTP(S) listener port. |
| `MYSQL_DATABASE_URL`, `MYSQL_USERNAME`, `MYSQL_PASSWORD` | MySQL connection. Use a dedicated account with least privilege. |
| `MONGODB_URI` | MongoDB connection URI. |
| `SFU_SERVICE_URL` | Leaf SFU HTTP API URL reachable by the Meet process. |
| `JWT_SECRET` | JWT signing secret. Set a high-entropy secret outside source control. |
| `SSL_ENABLED`, `SSL_KEY_ALIAS` | HTTPS enablement and keystore alias. Use a trusted production certificate. |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD` | Outbound email configuration. |
| `REQUIRE_EMAIL_VERIFICATION` | Whether account email verification is required. |
| `RECORDING_STORAGE_LOCATION` | Local recording storage location. Protect and back up recordings appropriately. |

Do not commit production credentials, private keys, recordings, or real participant data.

## Security

Review the security notes in [Deployment](docs/deployment.md) before deployment. In particular:

- The Meet SFU proxy route is currently permitted without Meet authentication, and the SFU API has no application-level authentication. Restrict SFU control access to trusted network paths.
- The current Meet SFU HTTP client uses a trust-all TLS configuration. Do not rely on it for production certificate validation.
- Use strong external secrets for JWT signing, databases, SMTP, and TLS; keep databases private.
- Expose only required HTTPS/WebSocket and SFU media ports.
- Leaf SFU multi-node coordination does not currently provide complete owner-aware signaling and inter-node media forwarding.

## License

This project is licensed under the Apache License 2.0. See [LICENSE](LICENSE) for the full text.

## Author

**Dhivyananthan R**  
[GitHub](https://github.com/dhivyanand) · [Email](mailto:dhivianand998@gmail.com)
