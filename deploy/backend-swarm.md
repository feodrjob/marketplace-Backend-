# Backend Swarm deployment

After CI succeeds on main, the Build workflow publishes commit-tagged images for
auth, catalog, media and MinIO. Deploy checks out that exact commit and compares
the source fingerprint and the currently deployed image against the last healthy
release of each service. Shared Gradle build inputs affect all three Java services;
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
