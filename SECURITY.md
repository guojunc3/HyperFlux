# Security Policy

## Scope

Smart NetworkBoost is a system-level network acceleration manager for HyperOS.
Security-relevant areas include the embedded LSPosed hooks and the optional root
extension.

## Supported versions

| Version | Supported |
|---|---|
| 1.0.x | Yes |

## Reporting a vulnerability

Please do **not** open a public issue for security vulnerabilities. Use GitHub
Private Vulnerability Reporting on this repository, or contact the maintainer
directly. Include a minimal reproduction, affected HyperOS version and impact.

## Built-in safeguards

- Debug signing keystore is generated at build time inside ignored `app/build/`
  and is never committed; production builds should use your own release keystore.
- LSP hooks perform explicit allowlist union only, validate dotted package names,
  and degrade to native behaviour on any error.
- Root extension backs up exact Settings values before first write, never modifies
  global routes, starts no daemon, and provides `restore` / `uninstall`.
