#include "ai/ai_key_store.h"
#include <libsecret/secret.h>

namespace orionx::ai {
static const SecretSchema* schema() {
  static const SecretSchema s = {"uk.community.orionx.ai", SECRET_SCHEMA_NONE,
                                 {{"provider", SECRET_SCHEMA_ATTRIBUTE_STRING}, {nullptr, SECRET_SCHEMA_ATTRIBUTE_STRING}}};
  return &s;
}
bool save_key(Provider p, const std::string& key) {
  GError* err = nullptr;
  bool ok = secret_password_store_sync(schema(), SECRET_COLLECTION_DEFAULT, "OrionX AI key", key.c_str(), nullptr, &err,
                                       "provider", provider_id(p), nullptr);
  if (err) g_error_free(err);
  return ok;
}
std::string load_key(Provider p) {
  GError* err = nullptr;
  gchar* v = secret_password_lookup_sync(schema(), nullptr, &err, "provider", provider_id(p), nullptr);
  std::string out = v ? v : "";
  if (v) secret_password_free(v);
  if (err) g_error_free(err);
  return out;
}
void clear_key(Provider p) {
  GError* err = nullptr;
  secret_password_clear_sync(schema(), nullptr, &err, "provider", provider_id(p), nullptr);
  if (err) g_error_free(err);
}
}  // namespace orionx::ai
