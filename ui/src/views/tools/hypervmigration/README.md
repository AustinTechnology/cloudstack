# Hyper-V Migration UI

The Vue workflow in `index.vue` uses only root-admin APIs. It deliberately renders only API allowlisted DTO fields; credentials are write-only references and are never displayed. The write controls remain disabled unless the server reports the engine and CloudStack safety adapters ready.
