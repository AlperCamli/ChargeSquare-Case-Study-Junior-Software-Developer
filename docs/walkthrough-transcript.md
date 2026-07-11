# Walkthrough transcript

Raw verification transcript from a clean volume — source material for README (step 7).

Recorded 2026-07-10. The volume was destroyed first, so Flyway created both schemas and seeds from scratch and the walkthrough starts on a virgin database.

Note: recorded during Stage 1, before JWT auth existed. Replaying these curls today requires logging in first and adding `-H "Authorization: Bearer $TOKEN"` — see the README's "Try the flow" for the current version.

## 1. Clean start

$ docker compose down -v
$ docker compose up --build -d
(postgres healthy, then station-service and session-service started)

$ curl -s http://localhost:8081/health
{"status":"UP","groups":["liveness","readiness"]}
(HTTP 200)

$ curl -s http://localhost:8082/health
{"status":"UP","groups":["liveness","readiness"]}
(HTTP 200)


## 2. §3.8 walkthrough (session ids start at 100 on a fresh DB)

$ curl -s -X POST http://localhost:8082/sessions -H 'Content-Type: application/json' -d '{"userId":7,"connectorId":10}'
{"sessionId":100,"userId":7,"connectorId":10,"status":"ACTIVE","startedAt":"2026-07-10T16:24:50.091730095Z","tariffSnapshot":{"pricePerKwh":8.50,"startFee":2.00,"currency":"TRY"}}
(HTTP 201)

$ curl -s http://localhost:8081/connectors/10
{"connectorId":10,"stationId":1,"type":"CCS2-DC","powerKw":60.0,"status":"OCCUPIED","tariff":{"tariffId":5,"pricePerKwh":8.50,"startFee":2.00,"currency":"TRY"}}
(HTTP 200)

$ curl -s -X POST http://localhost:8082/sessions/100/stop -H 'Content-Type: application/json' -d '{"energyKwh":12.5}'
{"sessionId":100,"status":"COMPLETED","startedAt":"2026-07-10T16:24:50.091730Z","endedAt":"2026-07-10T16:24:50.181452095Z","energyKwh":12.5,"cost":108.25,"currency":"TRY","walletBalanceAfter":391.75}
(HTTP 200)

$ curl -s http://localhost:8081/connectors/10
{"connectorId":10,"stationId":1,"type":"CCS2-DC","powerKw":60.0,"status":"AVAILABLE","tariff":{"tariffId":5,"pricePerKwh":8.50,"startFee":2.00,"currency":"TRY"}}
(HTTP 200)


## 3. Wallet continuity: second session on connector 11 (tariff 6: 5.75/kWh, no start fee)

$ curl -s -X POST http://localhost:8082/sessions -H 'Content-Type: application/json' -d '{"userId":7,"connectorId":11}'
{"sessionId":101,"userId":7,"connectorId":11,"status":"ACTIVE","startedAt":"2026-07-10T16:24:50.231276470Z","tariffSnapshot":{"pricePerKwh":5.75,"startFee":0.00,"currency":"TRY"}}
(HTTP 201)

$ curl -s -X POST http://localhost:8082/sessions/101/stop -H 'Content-Type: application/json' -d '{"energyKwh":10}'
{"sessionId":101,"status":"COMPLETED","startedAt":"2026-07-10T16:24:50.231276Z","endedAt":"2026-07-10T16:24:50.248685929Z","energyKwh":10,"cost":57.50,"currency":"TRY","walletBalanceAfter":334.25}
(HTTP 200)


## 4. Restart persistence (containers bounce, volume stays)

$ docker compose restart
(all three containers restarted)

$ curl -s http://localhost:8082/sessions/100
{"sessionId":100,"userId":7,"connectorId":10,"status":"COMPLETED","startedAt":"2026-07-10T16:24:50.091730Z","endedAt":"2026-07-10T16:24:50.181452Z","energyKwh":12.500,"cost":108.25,"tariffSnapshot":{"pricePerKwh":8.50,"startFee":2.00,"currency":"TRY"}}
(HTTP 200)

$ curl -s http://localhost:8082/sessions/101
{"sessionId":101,"userId":7,"connectorId":11,"status":"COMPLETED","startedAt":"2026-07-10T16:24:50.231276Z","endedAt":"2026-07-10T16:24:50.248686Z","energyKwh":10.000,"cost":57.50,"tariffSnapshot":{"pricePerKwh":5.75,"startFee":0.00,"currency":"TRY"}}
(HTTP 200)

$ curl -s http://localhost:8082/users/7/sessions
[{"sessionId":100,"userId":7,"connectorId":10,"status":"COMPLETED","startedAt":"2026-07-10T16:24:50.091730Z","endedAt":"2026-07-10T16:24:50.181452Z","energyKwh":12.500,"cost":108.25,"tariffSnapshot":{"pricePerKwh":8.50,"startFee":2.00,"currency":"TRY"}},{"sessionId":101,"userId":7,"connectorId":11,"status":"COMPLETED","startedAt":"2026-07-10T16:24:50.231276Z","endedAt":"2026-07-10T16:24:50.248686Z","energyKwh":10.000,"cost":57.50,"tariffSnapshot":{"pricePerKwh":5.75,"startFee":0.00,"currency":"TRY"}}]
(HTTP 200)

$ curl -s http://localhost:8081/stations/1/connectors
[{"connectorId":10,"stationId":1,"type":"CCS2-DC","powerKw":60.0,"status":"AVAILABLE","tariff":{"tariffId":5,"pricePerKwh":8.50,"startFee":2.00,"currency":"TRY"}},{"connectorId":11,"stationId":1,"type":"Type2-AC","powerKw":22.0,"status":"AVAILABLE","tariff":{"tariffId":6,"pricePerKwh":5.75,"startFee":0.00,"currency":"TRY"}}]
(HTTP 200)

## 5. Key-action log lines (docker compose logs session-service, same run)

```
session started 100
wallet debited: user 7, amount 108.25, balance 391.75
session stopped 100, charged 108.25
{"event":"SessionCompleted","sessionId":100,"userId":7,"connectorId":10,"energyKwh":12.5,"cost":108.25,"occurredAt":"2026-07-10T16:24:50.181452095Z"}
session started 101
wallet debited: user 7, amount 57.50, balance 334.25
session stopped 101, charged 57.50
{"event":"SessionCompleted","sessionId":101,"userId":7,"connectorId":11,"energyKwh":10,"cost":57.50,"occurredAt":"2026-07-10T16:24:50.248685929Z"}
```

## 6. Teardown

$ docker compose down   # volume kept
