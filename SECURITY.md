\# Security Policy



\## Project Status



PayMesh is an experimental financial settlement prototype intended for local educational and research use.



It must not be deployed as a real payment service.



\## Implemented Integrity Controls



\- Persistent payment identity constraints.

\- Canonical SHA-256 request hashing.

\- Conflicting payment identity detection.

\- Deterministic pessimistic account locking.

\- Atomic transaction settlement.

\- Non-negative balance constraints.

\- Debit and credit ledger arithmetic validation.

\- Persistent rejection outcomes.

\- Localhost-only application configuration.



\## Known Security Limitations



The current application does not implement production-grade authentication, authorization, sender identity verification, cryptographic payment signatures or transport security enforcement.



Persistent idempotency does not replace authentication or cryptographic authorization.



Database constraints do not independently enforce every cross-row accounting invariant.



Do not expose the payment endpoints to external networks.



\## Safe Local Operation



\- Use synthetic accounts and simulated funds.

\- Keep the payment API disabled unless performing an isolated demonstration.

\- Use separate development, test and benchmark databases.

\- Store local credentials in ignored configuration files or environment variables.

\- Replace example passwords before starting services.

\- Do not publish raw database backups, private keys, unsanitized JVM recordings or credential-bearing logs.



\## Vulnerability Reporting



For sensitive security findings, use the repository's private vulnerability reporting feature if it is enabled.



Do not disclose credentials, private system information or exploit details in a public issue.



\## Security Roadmap



Future work includes authenticated payment submission, account-level authorization, signed payment requests, replay threat analysis, transport security, audit controls and automated dependency security checks.
