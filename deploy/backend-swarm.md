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
It generates `/opt/marketplace/.media.env` (mode 0600) once for MinIO credentials
and the shared media/catalog token. Back up this file together with the media data
volume: replacing credentials or the token independently breaks the services. The
catalog receives its internal token during provisioning and is restarted once.

Media is routed at `/api/v1/media` on `APP_DOMAIN`. S3 is exposed at
`s3.${APP_DOMAIN}` via Traefik with a separate Let's Encrypt certificate; DNS must
resolve that host to the VM and ports 80/443 must be reachable. For nip.io the
subdomain resolves automatically. The configured browser origin is
`https://${APP_DOMAIN}`. The media application initializes its bucket policy and
lifecycle on startup. A failed pull leaves existing services untouched; failed
service updates attempt to restore the previous image. A failed first media setup
may leave one or both new services in place and requires operator inspection.

The VM must have enough memory and disk for the new JVM and MinIO. This workflow
changes images of existing services and bootstraps media; other stack configuration
changes require a separate reviewed infrastructure deployment. It does not apply
other service definitions or remove existing services.
