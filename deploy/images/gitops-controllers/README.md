# Frozen P4 controller rebuilds

D69 delivery now uses [local kind loading](../../../docs/local-kind-controller-delivery.md) for the five approved images including PostSync. Reuse frozen recipes and validated images; retain redistribution/publication blocks. Historical lab values are not a shared candidate. Render exact `Never` references from verified archive/scan receipts using `deploy/bootstrap/kind_controller_images.py`.


See [publication design](../../../docs/ghcr-controller-mirror.md) and
[bootstrap runbook](../../../docs/ghcr-controller-bootstrap.md).

`python3 prepare_sources.py --output NEW_DIRECTORY` validates locks and prints
the source plan without downloading. `--execute` requires a new directory and
fetches only SHA256-verified source and OS inputs. `rebuild.sh` runs inside the
pinned Go builder, followed by the four offline runtime Docker builds.

Refresh source, module and OS locks together in a reviewed PR. Preserve the
existing embedded tool security fixes and focused upstream tests. Never introduce
a dynamic package fallback or suppress a vulnerability to keep old inputs usable.
