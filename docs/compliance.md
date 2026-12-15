# Constitution compliance sweep (T125)

Run: `scripts/check-no-secrets.sh`, `docker compose -f deploy/docker-compose.yml config -q`, and the greps below. Last run: all clean.

| Rule | Check | Result |
|---|---|---|
| Schema only through Liquibase | `ddl-auto` appears only as `validate` | clean |
| No embedded broker, no mock JWT decoder, no H2 | grep `EmbeddedKafka`, `MockJwt`, `jwt()`, `H2` in tests and poms | none |
| Schema-per-service boundary | no `<other>_svc.` reference in service main code; `SchemaBoundaryIT` per service | clean |
| No secrets in the repository | `scripts/check-no-secrets.sh` (tracked `deploy/.env`, key/value patterns, private keys) | OK |
| Compose valid | `docker compose config -q` | OK |
| Simulated parts labelled | `docs/simulation.md` | present |
| Every BR/NFR/T/NT id has a test | `TraceabilityCoverageTest`, `docs/traceability.md` | covered |
| No silenced or retried tests | `TraceabilityCoverageTest.noTestIsSilenced` | clean |

Known deviations: `e2e-client`/`e2e-verifier` exist in the Keycloak realm in every profile; Loan-side poison on decision/disbursement events is only dead-lettered.
