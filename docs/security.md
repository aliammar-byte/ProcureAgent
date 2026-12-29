# Security status

Opaque 256-bit bearer tokens expire after 12 hours and are stored only as SHA-256 digests. Passwords use BCrypt. Logout revokes the database session. Invitation tokens are bound to the invited email, expire after seven days, and cannot be accepted twice. Membership checks run on tenant operations; removal takes effect on the next request. A row lock protects the final-owner rule.

Requisitions use organization-scoped queries and tenant-consistent foreign keys. Supplier document access requires an authorized organization role. PDF uploads are size-limited, signature-checked, parsed with PDFBox, and kept in PostgreSQL. Downloads use a fixed filename and an attachment response.

The browser currently keeps the bearer token in session storage. This exposes it to script injection if an XSS defect exists. The application is not production ready: rate limiting, secure cookie design, CSP and other headers, CSRF review, document malware scanning, and more authorization tests remain to be implemented. No supplier portal role exists yet.
