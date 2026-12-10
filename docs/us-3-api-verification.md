# US-3 API verification

## US-3.2

Checked on 2026-12-10 with Java 21, real PostgreSQL 17 and a running Catalog HTTP server.

Manual requests: seller list without JWT -> 401; seller JWT on admin list -> 403;
size=101 -> 400 problem+json; own HIDDEN filter with no matching products -> 200,
items=[], page=0, size=20, total=0.

ManagedProductHttpIntegrationTest uses real HTTP, JWT signature verification and PostgreSQL.
Auth shop responses are controlled. It checks expired/refresh/malformed tokens, BUYER rejection,
foreign product 403, missing product 404, all-status visibility, stable pagination,
status/seller/category filters, invalid and repeated parameters.

The generated contract is served at /v3/api-docs and /v3/api-docs.yaml;
its checked-in snapshot is /openapi/catalog.yaml.
