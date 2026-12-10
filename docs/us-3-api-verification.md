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

## US-3.3

Manual HTTP against running Auth + Catalog + PostgreSQL: seeded SELLER login -> 200;
create with whitespace around title -> 201, trimmed title, ACTIVE status; full replacement
-> 200; blank title, title of 256 characters and zero price -> 422; fractional price -> 400.

ManagedProductHttpIntegrationTest also checks admin create with explicit sellerId,
immutable seller, foreign update 403, missing mandatory fields, confirmed image ownership,
image ordering and persistence, removal of old links on PUT, missing/pending/foreign images
and Media outage -> 503. Media HTTP integration verifies the private lookup token and
that public metadata never exposes ownerId. PostgreSQL and MinIO are real containers;
outbound services in Catalog tests have controlled HTTP responses.

Manual image flow against real Auth, Catalog, Media, PostgreSQL and MinIO:
upload ticket 200 -> presigned PUT 200 -> confirm 200 CONFIRMED -> public bytes match;
private lookup without token 403, with service token 200 and owner metadata;
create with confirmed image 201; delete attached image 409; PUT without imageIds 200;
delete detached image 204. No external service stubs were used in this flow.
