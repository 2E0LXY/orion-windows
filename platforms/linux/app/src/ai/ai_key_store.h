// API keys live in the desktop secret service (GNOME Keyring / KWallet) via libsecret. Never on disk by Orion.
#pragma once
#include <string>
#include "ai/orion_assistant.h"
namespace orionx::ai {
bool save_key(Provider p, const std::string& key);
std::string load_key(Provider p);   // empty if none
void clear_key(Provider p);
}  // namespace orionx::ai
