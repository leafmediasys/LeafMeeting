# Leaf Meeting architecture

## Overview

Leaf Meeting is a Spring Boot meeting application. It serves the web client and REST API, authenticates users with JWTs, coordinates meeting participation and real-time events, and connects to Leaf SFU for WebRTC media. MySQL stores relational meeting and account data; MongoDB stores document-oriented messages, notifications, activity, and meeting events.

```mermaid
flowchart LR
    Browser["Browser<br/>Meet UI · camera / microphone"]:::client

    subgraph Meet["LEAF MEETING · Spring Boot"]
        direction TB
        Web["Web UI · REST API<br/>authentication / meeting lifecycle"]:::app
        Stomp["WebSocket · STOMP<br/>presence · chat · meeting events"]:::app
        SfuProxy["Same-origin SFU proxy<br/>/api/v1/sfu/**"]:::proxy
        Services["Application services<br/>users · meetings · participants"]:::app
        Web --> Services
        Stomp --> Services
    end

    Sql[("MySQL<br/>accounts · meetings · sessions<br/>configuration · outbox")]:::data
    Docs[("MongoDB<br/>messages · notifications<br/>activity · meeting events")]:::data
    Sfu["LEAF SFU<br/>room / peer control API<br/>process-local live room state"]:::sfu
    Media["SFU media transport<br/>ICE · DTLS-SRTP · RTP/RTCP"]:::media

    Browser -->|"HTTPS · UI and REST"| Web
    Browser <-->|"WSS · STOMP"| Stomp
    Services -->|"JPA"| Sql
    Services -->|"MongoDB driver"| Docs
    Services -->|"private HTTP · room and peer lifecycle"| Sfu
    Browser -->|"HTTPS signaling via Meet proxy"| SfuProxy
    SfuProxy -->|"forwarded HTTP signaling"| Sfu
    Browser <-->|"direct WebRTC media · UDP (or configured TCP)"| Media
    Sfu --> Media

    classDef client fill:#e8f1ff,stroke:#3167a8,stroke-width:2px,color:#142b45;
    classDef app fill:#e9f7f2,stroke:#25836b,stroke-width:1.5px,color:#123d32;
    classDef proxy fill:#fff4db,stroke:#b77a12,stroke-width:1.5px,color:#49330d;
    classDef data fill:#e5f6fa,stroke:#25859a,stroke-width:2px,color:#103b45;
    classDef sfu fill:#f5fbf8,stroke:#25836b,stroke-width:2px,color:#123d32;
    classDef media fill:#f0eaff,stroke:#7952a8,stroke-width:2px,color:#302047;
```

## Meeting and media flow

1. The user loads the Meet UI and calls authenticated REST endpoints over HTTPS. JWT-authenticated STOMP over WebSocket (`/ws`) carries chat, presence, participant, and meeting events.
2. Starting a meeting creates its live session in Meet and asks Leaf SFU to create a media room. Meet stores the SFU room identifier with the session. Room provisioning is currently best-effort; a meeting may start without working SFU media if that request fails.
3. When a participant joins, Meet registers the participant as a peer in the SFU room and updates meeting state.
4. The browser sends SFU room/peer and WebRTC signaling requests through Meet's same-origin `/api/v1/sfu/**` reverse-proxy route. Meet forwards those HTTP requests to its configured SFU service URL.
5. After signaling, the browser establishes ICE and DTLS-SRTP directly with the SFU media socket. Media packets do not travel through the Meet REST or WebSocket server. The SFU forwards tracks between subscribed peers in that room.
6. On participant departure, Meet removes the peer. On meeting end, it asks the SFU to remove the room and its resources.

The browser's signaling proxy path and the media path are separate. A reachable `SFU_SERVICE_URL` allows the Meet server to contact SFU APIs, but remote browsers also need a routable media address advertised by the SFU.

## Service boundaries and state

- **Meet:** user and meeting business rules, authentication, REST endpoints, STOMP events, persistence, and SFU room/peer lifecycle requests.
- **Leaf SFU:** WebRTC signaling/control APIs and media forwarding. Live rooms, peers, transports, ICE, and DTLS-SRTP state are held in each SFU process's memory.
- **MySQL:** relational entities such as users, meetings, participants, meeting sessions, invitations, and configuration.
- **MongoDB:** document-backed messages, notifications, user activity, and meeting events.
- **SMTP:** optional email delivery, including account verification when enabled.

The SFU service API currently has no application-level authentication. Its room state is process-local; a Meet or SFU restart can interrupt active meetings. For the SFU's network, security, and multi-node limitations, see the [Leaf SFU deployment guide](../../sfu/docs/deployment.md).
