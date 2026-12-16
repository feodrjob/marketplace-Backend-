# Backend Swarm deployment

After CI succeeds on main, the Build workflow publishes commit-tagged images for
auth, catalog, media, commerce and MinIO. Deploy checks out that exact commit and compares
the source fingerprint and the currently deployed image against the last healthy
release of each service. Shared Gradle build inputs affect all four JVM services;
MinIO is tracked independently. The first run updates existing backend services to
establish the baseline. All required images are pulled before any service is
changed. Subsequent runs update only services whose inputs or deployed image changed.

For initial media provisioning, deploy applies `infra/media-stack.yml` without
`--prune` to the existing `marketplace` stack. It creates only the two services,
using existing overlay networks and a persistent `marketplace_media_data` volume.
Runtime settings come from GitHub production Secrets/Variables, documented in
[environment.md](environment.md). Deploy writes `.env` and `.media.env` with mode
0600 and preserves image pins. It applies runtime environment and Traefik host
rule changes independently of source fingerprints. Database credential changes
are rejected until an explicit database rotation has been performed.

Media is routed at `/api/v1/media` on `APP_DOMAIN`. S3 is exposed at
`s3.${APP_DOMAIN}` via Traefik with a separate Let's Encrypt certificate; DNS must
resolve that host to the VM and ports 80/443 must be reachable. For nip.io the
subdomain resolves automatically. The configured browser origin is
`https://${APP_DOMAIN}`. The media application initializes its bucket policy and
lifecycle on startup. A failed pull leaves existing services untouched; failed
service updates attempt to restore the previous image. A failed first media setup
may leave one or both new services in place and requires operator inspection.

The VM must have enough memory and disk for the new JVM and MinIO. This workflow
changes images of existing services and bootstraps media; other service-definition, network and storage changes require a separate infrastructure deployment. It does not apply
other service definitions or remove existing services.

## Commerce

Deploy applies `infra/commerce-stack.yml` to the existing `marketplace` stack,
without `--prune`. It creates or updates only Commerce and reuses the
`marketplace_app-net` and `traefik-public` overlay networks. The image is pinned
to the tested commit and registry digest; its stack definition participates in
its source fingerprint. Swarm rolls back failed updates and deployment verifies
the resulting image and container health before recording a release.

Set production secret `CATALOG_COMMERCE_INTERNAL_TOKEN` to a stable random value
of at least 32 bytes. Runtime configuration supplies it to both Catalog and
Commerce along with the existing JWT key and database credentials. Flyway creates
the `commerce` schema in the existing database. Commerce calls Catalog at
`http://catalog:8083`; Catalog queries Commerce at `http://commerce:8084`.

Traefik routes `/api/v1/cart`, `/api/v1/wallet`, `/api/v1/orders`,
`/api/v1/seller/orders`, `/api/v1/admin/orders` and `/api/v1/admin/wallets`
to port 8084 on the existing application domain. No host port is published and
`/internal/` endpoints are not exposed through Commerce's router. Existing
Catalog product/admin routes keep their current ownership.

Verify with a buyer account: wallet and cart reads, add/change/remove a cart item,
bonus top-up with a UUID `Idempotency-Key`, checkout, order read and cancellation.
Repeat top-up/checkout using the same key to verify they are not duplicated.
Unauthenticated public Commerce endpoints must return 401; Catalog's internal
order-history lookup must succeed using the shared service token.
