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

## US-3.4

Manual HTTP with real Auth, Catalog and PostgreSQL, and a controlled Commerce HTTP fixture:
HIDDEN -> 200; repeated HIDDEN -> 200; ACTIVE -> 200. Malformed Commerce response -> 503,
product remains ACTIVE. hasOrders=true -> 409 and a subsequent GET confirms committed ARCHIVED;
republish -> 409. hasOrders=false on a fresh product -> 204 with no body.

Automated HTTP tests also cover foreign changes, admin status change, missing/invalid status,
Commerce 503, missing/null/string/numeric hasOrders and physical removal. None of those
Commerce failures may mutate the product.

Commerce currently has no order-history implementation in the repository. No production
fake history service or order schema is introduced: the real deployment must provide
GET /internal/orders/has-product/{id} and CATALOG_COMMERCE_INTERNAL_TOKEN. Until then,
DELETE returns 503 and preserves the product. Both successful delete paths were checked
with controlled HTTP responses, not with a working order service.

## MAR-68 API contract

Manual with real Auth and Catalog: ADMIN login 200; /admin/sellers?size=1 -> 200,
total=2; q=seller.tech -> 200, total=1; size=101 -> 400.

Auth directory integration checks admin-only access, literal/case-insensitive company/email
search, stable pagination and invalid parameters against PostgreSQL. Catalog HTTP integration
checks token forwarding and encoded query values. OpenAPI tests check success schemas,
problem+json error schemas, 204 without a body, integer bonus price and hidden internal routes.
The contract is documented in docs/product-management-api.md and the generated YAML snapshot.

## Full verification

2026-12-10: gradlew.bat build --console=plain --max-workers=2 passed for all modules.
Auth: 74 tests, Catalog: 112 tests, Media: 12 tests, all without failures/errors/skips.
Commerce has no tests or order-history implementation. GitHub Backend CI for US-3.2
also passed. CI/deploy workflow definitions were not changed.

Additional manual US-3.1 checks: guest upload 401, BUYER upload 403, >10 MiB 413,
SVG 415, confirm before PUT 404, public metadata without ownerId. A confirmed image
was linked to two products: detaching from one still caused Media DELETE 409;
after detaching from both, DELETE returned 204. Real Auth/Catalog/Media/PostgreSQL/MinIO.
