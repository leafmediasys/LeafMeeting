# Leaf Meeting deployment

This guide covers a single Meet instance connected to a Leaf SFU instance. Both applications are separate services and should be built and configured independently. For SFU-specific ports and deployment details, see the [Leaf SFU deployment guide](../../sfu/docs/deployment.md).

## Requirements

- Java 21.
- MySQL for relational Meet data.
- MongoDB for document-backed data.
- A Leaf SFU service for WebRTC room control and media.
- A production SMTP service when email verification or email delivery is required.
- A browser-accessible HTTPS origin and a network path from browsers to the SFU's advertised media address.

## Build and run

Build and run Meet from its project directory:

```powershell
.\mvnw.cmd test
.\mvnw.cmd package
java -jar target\leaf-meeting-0.0.1-SNAPSHOT.war
```

Build and run Leaf SFU separately from the sibling `sfu` project directory:

```powershell
.\mvnw.cmd test
.\mvnw.cmd package
java -jar target\leaf-sfu-0.0.1-SNAPSHOT.jar
```

Alternatively, deploy the Meet WAR to a compatible servlet container. Run the SFU as its own Spring Boot service. Keep databases and SFU reachable from the Meet host over private network paths.

## Connect Meet to Leaf SFU

Meet's `SFU_SERVICE_URL` is used server-side for both its SFU lifecycle client and the `/api/v1/sfu/**` signaling proxy. Set it to the SFU HTTP API endpoint reachable from the Meet process. For same-host local development, use `http://127.0.0.1:445`.

The browser sends SFU HTTP signaling through Meet's same-origin proxy, so browsers do not need direct access to the SFU HTTP API. WebRTC media is different: browsers connect directly to the media address advertised by SFU. Configure `SFU_MEDIA_HOST` to a DNS name or IP reachable from the participants, and open the SFU media transport/port in firewalls and NAT rules.

Example local development configuration:

```powershell
$env:SFU_SERVICE_URL = "http://127.0.0.1:445"
$env:SFU_MEDIA_HOST = "127.0.0.1"
```

This address pair is only suitable when Meet, SFU, and the browser run on the same host. For remote participants, replace the media host with a publicly or privately routable address appropriate to the deployment. Do not configure a browser-facing media address as loopback unless the browser itself runs on the SFU host.

## Configuration checklist

Meet reads defaults from `src/main/resources/application.properties`; environment variables can override the deployment-specific values.

| Setting | Purpose |
|---|---|
| `MEET_PORT` | Meet HTTP(S) listener port; defaults to `8443`. |
| MySQL connection settings | Configure the JDBC URL, username, and password. Use a dedicated least-privilege account. |
| `MONGODB_URI` | MongoDB connection URI and database. |
| `SFU_SERVICE_URL` | SFU HTTP API endpoint reachable from the Meet server; use `http://127.0.0.1:445` for same-host local development. |
| `JWT_SECRET` | Signing secret for Meet access/refresh tokens. Replace the development default with a high-entropy secret and keep it out of source control. |
| `SSL_ENABLED`, `SSL_KEY_ALIAS` | Meet HTTPS settings. Configure a valid production certificate/keystore and protect its password and private key. |
| SMTP settings | Configure the host, port, and credentials required by your mail provider. Enable authentication/TLS as appropriate. |
| `REQUIRE_EMAIL_VERIFICATION` | Whether account email verification is enforced; disabled by default. |
| `RECORDING_STORAGE_LOCATION` | Local recording storage directory. Back it up and restrict filesystem access if recordings are used. |

Confirm the exact property names and defaults against the current `application.properties` before deployment. Never commit production credentials, private keys, real participant data, or recordings.

## Production network layout

1. Put the Meet HTTPS endpoint behind a trusted ingress/reverse proxy or configure its production certificate directly. Terminate TLS securely and forward WebSocket upgrades for `/ws`.
2. Keep MySQL and MongoDB private; allow connections only from Meet and operationally required hosts.
3. Keep the SFU HTTP API private and reachable from Meet. The Meet proxy route `/api/v1/sfu/**` is currently permitted without Meet authentication, and the SFU API itself has no application authentication. Restrict access at the network edge; do not treat the proxy path as an authorization boundary.
4. Allow browser-to-SFU media traffic on the configured UDP media port (default `10000`); open the optional TCP media port only if configured and required. The SFU HTTP API default is `445`. Consult the SFU guide for control and relay ports.
5. Use a media host advertised by SFU that clients can actually route to. HTTP(S) ingress alone does not carry WebRTC UDP media.
6. Use trusted TLS for service-to-service traffic. The current Meet SFU HTTP client uses a trust-all TLS configuration intended for development/self-signed certificates; do not depend on that as production certificate validation.
7. Back up the SQL and MongoDB stores and any recording storage. Monitor Meet, SFU, database connectivity, WebSocket sessions, ICE/DTLS failures, and media reachability.

## Multi-node considerations

Do not assume horizontal scaling is enabled by running additional Meet or SFU processes. Meet uses an in-process STOMP simple broker, so WebSocket connections and message delivery are local to each Meet process. Multiple Meet replicas require an explicit plan for WebSocket routing and shared message delivery.

Leaf SFU's multi-node support is currently a coordination prototype: Memcached shares selected metadata, but active rooms and media state remain local to each SFU process. Inter-SFU media relay and complete owner-aware signaling routing are not integrated. A load balancer must not send room-specific signaling requests to arbitrary SFU nodes. Review the [SFU multi-node limitations](../../sfu/docs/deployment.md#multi-node-limitations) before testing a cluster.

## Security notes

- Configure production JWT, database, SMTP, and TLS secrets outside source control.
- Keep Meet, database, and SFU control APIs behind trusted network boundaries.
- Limit the public surface to required HTTPS/WebSocket and WebRTC media ports.
- Review authorization for REST and STOMP operations, CORS/proxy behavior, user admission, and meeting ownership before exposing the service publicly.
- The SFU's current media and multi-node limitations are documented in its [security considerations](../../sfu/docs/deployment.md#security-considerations).
