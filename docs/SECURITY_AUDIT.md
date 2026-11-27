# PayMesh Security Audit

## 1. Audit Information

| Parameter | Value |
|---|---|
| Audit date | 27 November 2026 |
| Target release | v0.4.0 |
| Security analysis tool | OWASP Dependency-Check |
| Scanner version | 13.0.0 |
| Vulnerability data source | National Vulnerability Database |
| CVSS failure threshold | 7.0 |
| Application build version | 0.0.1-SNAPSHOT |
| Benchmark suite version | 1.1.0 |

## 2. Dependency Analysis Results

| Metric | Application | Benchmark Before Remediation | Benchmark After Remediation |
|---|---:|---:|---:|
| Dependencies scanned | 93 | 3 | 3 |
| Unique dependencies | 47 | 2 | 3 |
| Vulnerable dependencies | 0 | 1 | 0 |
| Vulnerabilities detected | 0 | 4 | 0 |
| Vulnerabilities suppressed | 0 | 0 | 0 |

## 3. Identified Security Findings

The initial benchmark dependency analysis detected four vulnerabilities associated with:

`com.fasterxml.jackson.core:jackson-databind:2.17.2`

The findings included high-severity polymorphic deserialization validation issues and medium-severity deserialization-related issues.

## 4. Remediation

Jackson Databind was upgraded from version 2.17.2 to version 2.23.0 in the publication benchmark module.

The main PayMesh application dependencies were not changed.

No vulnerability suppression rules were introduced to bypass the findings. The CVSS failure threshold remained unchanged.

## 5. Post-Remediation Results

The benchmark module reported zero vulnerable dependencies, zero detected vulnerabilities and zero suppressed vulnerabilities.

The final benchmark dependency report was generated on 27 November 2026 at 01:53:14 IST.

Following the dependency upgrade, the benchmark module was recompiled and targeted read and payment settlement smoke tests were performed against an isolated PostgreSQL environment.

## 6. Historical Benchmark Integrity

Historical performance experiments were conducted using Jackson Databind 2.17.2.

The publication benchmark module uses Jackson Databind 2.23.0.

Historical measurements remain associated with their original experimental configuration. Post-remediation smoke tests validate compatibility and are not included in the historical performance statistics.

## 7. Audit Limitations

Dependency-Check performs best-effort third-party dependency vulnerability analysis.

Zero detected vulnerabilities does not guarantee the absence of security weaknesses.

The dependency analysis does not constitute penetration testing, comprehensive source code security analysis, container image scanning or production security certification.

A Maven repository certificate warning was observed during the initial benchmark scan. TLS certificate verification was not intentionally disabled.

The current application remains an experimental local payment settlement prototype without production-grade authentication and authorization.

Full scanner reports are retained in the private experimental workspace.

## 8. Repository Secret Detection

Gitleaks v8.30.1, 27 November 2026.

| Scan | Approximate bytes scanned | Detected secrets |
|---|---:|---:|
| Git history (7 commits) | 276,972 | 0 |
| Staged v0.4.0 release changes | 171,705 | 0 |

Both scans reported no leaks found. The scanner used a read-only repository mount and disabled networking. Automated detection does not guarantee the absence of all possible secrets. These counts describe the historical audit, not the v0.4.1 patch.
