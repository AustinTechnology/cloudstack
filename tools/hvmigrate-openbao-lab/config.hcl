storage "file" {
  path = "/bao/data"
}
listener "tcp" {
  address = "0.0.0.0:8200"
  tls_cert_file = "/bao/tls/server.crt"
  tls_key_file = "/bao/tls/server.key"
  tls_min_version = "tls12"
}
api_addr = "https://localhost:18200"
cluster_addr = "https://127.0.0.1:8201"
ui = false
