# Security Policy

The privacy and security of Axiom users' local documents are a priority.

## Supported Versions

| Version | Status |
| :--- | :--- |
| Latest release on `main` (`v1.5.x`) | Supported |
| Older versions | No security support; please update to the latest release |

## Reporting a Vulnerability

Do **not** post vulnerabilities, tokens, keys, books, databases, unredacted logs, or screenshots containing personal data in public issues or pull requests.

1. Use **Report a vulnerability** in the GitHub **Security** tab ([open a private advisory](https://github.com/PabloValencia14/Axiom/security/advisories/new)).
2. If that option is unavailable, contact the maintainer privately using the security email listed on their GitHub profile.
3. Include:
   - Affected component (reader, native conversion, Drive, AI, OpenAlex, OCR, etc.).
   - Estimated impact.
   - Minimal reproduction steps or proof of concept **without third-party data**.

There is no guaranteed response SLA, but reports will be reviewed as soon as possible.

## Scope and Credentials

- If a personal credential (OpenRouter, Google Drive, ChatGPT, keystore) was exposed, **revoke it first** with its provider before submitting the report.
- Never include real secrets, private files, or library databases in any report.
