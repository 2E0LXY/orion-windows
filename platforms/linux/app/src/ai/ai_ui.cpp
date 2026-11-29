#include "ai/ai_ui.h"

#include <condition_variable>
#include <mutex>
#include <thread>

#include "ai/ai_key_store.h"

namespace orionx::ai {
namespace {

constexpr int kFabSize = 54;
const Provider kProviders[] = {Provider::Anthropic, Provider::OpenAI, Provider::Gemini};
const char* kModeNames[] = {"Ask every time", "Block", "Always allow"};

// ---------- tiny persisted settings (~/.config/orionx/ai.ini); keys themselves live in libsecret ----------
struct Config {
  GKeyFile* kf = g_key_file_new();
  std::string path = std::string(g_get_user_config_dir()) + "/orionx/ai.ini";
  Config() { g_key_file_load_from_file(kf, path.c_str(), G_KEY_FILE_NONE, nullptr); }
  ~Config() { g_key_file_unref(kf); }
  void save() {
    gchar* dir = g_path_get_dirname(path.c_str());
    g_mkdir_with_parents(dir, 0700);
    g_free(dir);
    g_key_file_save_to_file(kf, path.c_str(), nullptr);
  }
  std::string get(const std::string& k, const std::string& def = "") {
    gchar* v = g_key_file_get_string(kf, "ai", k.c_str(), nullptr);
    std::string out = v ? v : def;
    g_free(v);
    return out;
  }
  void set(const std::string& k, const std::string& v) { g_key_file_set_string(kf, "ai", k.c_str(), v.c_str()); save(); }
  bool flag(const std::string& k) { return get(k) == "1"; }
  void set_flag(const std::string& k, bool v) { set(k, v ? "1" : "0"); }
  int num(const std::string& k, int def) { std::string v = get(k); return v.empty() ? def : atoi(v.c_str()); }
};

// Run fn on the GTK main thread and wait for its value (used from the assistant worker thread).
template <typename T>
T on_main(std::function<void(std::function<void(T)>)> start) {
  struct S { std::mutex m; std::condition_variable cv; bool done = false; T v{}; } s;
  struct Ctx { S* s; std::function<void(std::function<void(T)>)> start; } ctx{&s, std::move(start)};
  g_main_context_invoke(nullptr, [](gpointer p) -> gboolean {
    Ctx* c = static_cast<Ctx*>(p);
    c->start([c](T v) { std::lock_guard<std::mutex> l(c->s->m); c->s->v = std::move(v); c->s->done = true; c->s->cv.notify_all(); });
    return G_SOURCE_REMOVE;
  }, &ctx);
  std::unique_lock<std::mutex> l(s.m);
  s.cv.wait(l, [&] { return s.done; });
  return s.v;
}

}  // namespace

struct AiUi::Impl : Host {
  AiUi* owner;
  GtkOverlay* overlay;
  BrowserBridge* bridge;
  Config cfg;
  GtkWidget *fab = nullptr, *panel = nullptr, *transcript = nullptr, *entry = nullptr, *send_btn = nullptr, *scroller = nullptr;
  std::unique_ptr<Assistant> assistant;
  bool running = false;
  double fab_x = 0, fab_y = 0, drag_x0 = 0, drag_y0 = 0;
  bool moved = false;

  Impl(AiUi* o, GtkOverlay* ov, BrowserBridge* b) : owner(o), overlay(ov), bridge(b) { assistant = std::make_unique<Assistant>(this); }

  // ----- Host (worker thread) -----
  bool can_control() override { return !on_main<bool>([this](auto done) { done(!bridge->is_private()); }) ? false : true; }
  std::string perform(const std::string& tool, const std::string& args) override {
    return on_main<std::string>([this, tool, args](auto done) { bridge->perform(tool, args, done); });
  }
  bool approve(const std::string& tool, const std::string& detail) override {
    return on_main<bool>([this, tool, detail](auto done) {
      GtkAlertDialog* dlg = gtk_alert_dialog_new("Allow this browser action?");
      gtk_alert_dialog_set_detail(dlg, detail.c_str());
      const char* buttons[] = {"Deny", "Allow once", nullptr};
      gtk_alert_dialog_set_buttons(dlg, buttons);
      gtk_alert_dialog_set_cancel_button(dlg, 0);
      gtk_alert_dialog_set_default_button(dlg, 0);
      struct Cb { std::function<void(bool)> done; };
      gtk_alert_dialog_choose(dlg, bridge->window(), nullptr, [](GObject* src, GAsyncResult* res, gpointer p) {
        std::unique_ptr<Cb> cb(static_cast<Cb*>(p));
        int idx = gtk_alert_dialog_choose_finish(GTK_ALERT_DIALOG(src), res, nullptr);
        cb->done(idx == 1);
      }, new Cb{done});
      g_object_unref(dlg);
    });
  }
  Mode mode(const std::string& tool) override { return (Mode)cfg.num("mode_" + tool, (int)Mode::Ask); }
  void on_text(const std::string& line) override {
    auto* s = new std::string(line);
    g_idle_add_full(G_PRIORITY_DEFAULT, [](gpointer p) -> gboolean {
      auto* pair = static_cast<std::pair<Impl*, std::string*>*>(p);
      pair->first->append(*pair->second);
      delete pair->second;
      delete pair;
      return G_SOURCE_REMOVE;
    }, new std::pair<Impl*, std::string*>(this, s), nullptr);
  }

  // ----- UI (main thread) -----
  void append(const std::string& line) {
    if (!transcript) return;
    GtkTextBuffer* b = gtk_text_view_get_buffer(GTK_TEXT_VIEW(transcript));
    GtkTextIter end;
    gtk_text_buffer_get_end_iter(b, &end);
    gtk_text_buffer_insert(b, &end, (line + "\n\n").c_str(), -1);
    GtkAdjustment* adj = gtk_scrolled_window_get_vadjustment(GTK_SCROLLED_WINDOW(scroller));
    gtk_adjustment_set_value(adj, gtk_adjustment_get_upper(adj));
  }
  Provider provider() { return (Provider)cfg.num("provider", 0); }
  std::string model(Provider p) { return cfg.get(std::string("model_") + provider_id(p), default_model(p)); }
  bool verified(Provider p) { return cfg.flag(std::string("verified_") + provider_id(p)) && !load_key(p).empty(); }

  void update_fab() {
    if (!fab) return;
    bool show = verified(provider()) && !bridge->is_private() && !(panel && gtk_widget_get_visible(panel));
    gtk_widget_set_visible(fab, show);
  }
  void set_running(bool r) {
    running = r;
    gtk_button_set_label(GTK_BUTTON(send_btn), r ? "Stop" : "Send");
  }
  void submit(const std::string& task) {
    if (running) { assistant->stop(); return; }
    if (task.empty()) return;
    Provider p = provider();
    std::string key = load_key(p);
    if (key.empty()) { append("Add your API key in AI settings first."); return; }
    auto go = [this, p, key, task]() {
      set_running(true);
      std::string mdl = model(p);
      std::thread([this, p, key, task, mdl]() {
        assistant->run(p, mdl, key, task);
        g_idle_add([](gpointer d) -> gboolean { auto* i = static_cast<Impl*>(d); i->set_running(false); return G_SOURCE_REMOVE; }, this);
      }).detach();
    };
    if (cfg.flag(std::string("consent_") + provider_id(p))) { go(); return; }
    GtkAlertDialog* dlg = gtk_alert_dialog_new("Send data to %s?", provider_name(p));
    gtk_alert_dialog_set_detail(dlg, "Your task and any page content you approve will be sent to the provider using your own API key and under their terms. OrionX never sees your key or data.");
    const char* buttons[] = {"Cancel", "I understand", nullptr};
    gtk_alert_dialog_set_buttons(dlg, buttons);
    struct Cb { Impl* self; Provider p; std::function<void()> go; };
    gtk_alert_dialog_choose(dlg, bridge->window(), nullptr, [](GObject* src, GAsyncResult* res, gpointer d) {
      std::unique_ptr<Cb> cb(static_cast<Cb*>(d));
      if (gtk_alert_dialog_choose_finish(GTK_ALERT_DIALOG(src), res, nullptr) == 1) {
        cb->self->cfg.set_flag(std::string("consent_") + provider_id(cb->p), true);
        cb->go();
      }
    }, new Cb{this, p, go});
    g_object_unref(dlg);
  }

  static void on_send(GtkWidget*, gpointer d) {
    auto* self = static_cast<Impl*>(d);
    std::string t = gtk_editable_get_text(GTK_EDITABLE(self->entry));
    if (!self->running) gtk_editable_set_text(GTK_EDITABLE(self->entry), "");
    self->submit(t);
  }
  static void on_chip(GtkWidget* b, gpointer d) {
    auto* self = static_cast<Impl*>(d);
    self->submit((const char*)g_object_get_data(G_OBJECT(b), "task"));
  }

  void build() {
    // ---- floating button ----
    fab = gtk_drawing_area_new();
    gtk_widget_set_size_request(fab, kFabSize, kFabSize);
    gtk_widget_set_halign(fab, GTK_ALIGN_START);
    gtk_widget_set_valign(fab, GTK_ALIGN_START);
    gtk_widget_set_tooltip_text(fab, "OrionX AI assistant. Click to open, drag to move");
    gtk_accessible_update_property(GTK_ACCESSIBLE(fab), GTK_ACCESSIBLE_PROPERTY_LABEL, "OrionX AI assistant", -1);
    gtk_drawing_area_set_draw_func(GTK_DRAWING_AREA(fab), [](GtkDrawingArea*, cairo_t* cr, int w, int h, gpointer) {
      double r = std::min(w, h) / 2.0;
      cairo_arc(cr, w / 2.0, h / 2.0, r, 0, 2 * G_PI);
      cairo_set_source_rgba(cr, 0.10, 0.14, 0.20, 0.94);
      cairo_fill(cr);
      cairo_arc(cr, w / 2.0, h / 2.0, r - 1.5, 0, 2 * G_PI);   // ring stands in for the Orion mark
      cairo_set_source_rgba(cr, 0.55, 0.75, 1.0, 0.9);
      cairo_set_line_width(cr, 2.5);
      cairo_stroke(cr);
      cairo_select_font_face(cr, "sans", CAIRO_FONT_SLANT_NORMAL, CAIRO_FONT_WEIGHT_BOLD);
      cairo_set_font_size(cr, r * 0.78);
      cairo_text_extents_t e;
      cairo_text_extents(cr, "AI", &e);
      cairo_set_source_rgb(cr, 0.96, 0.98, 1.0);
      cairo_move_to(cr, w / 2.0 - e.width / 2 - e.x_bearing, h / 2.0 - e.height / 2 - e.y_bearing);
      cairo_show_text(cr, "AI");
    }, nullptr, nullptr);
    fab_x = cfg.num("fab_x", -1);
    fab_y = cfg.num("fab_y", -1);
    place_fab();
    GtkGesture* drag = gtk_gesture_drag_new();
    g_signal_connect(drag, "drag-begin", G_CALLBACK(+[](GtkGestureDrag*, double, double, gpointer d) {
      auto* s = static_cast<Impl*>(d); s->drag_x0 = s->fab_x; s->drag_y0 = s->fab_y; s->moved = false; }), this);
    g_signal_connect(drag, "drag-update", G_CALLBACK(+[](GtkGestureDrag*, double dx, double dy, gpointer d) {
      auto* s = static_cast<Impl*>(d);
      if (std::abs(dx) > 6 || std::abs(dy) > 6) s->moved = true;
      if (s->moved) { s->fab_x = s->drag_x0 + dx; s->fab_y = s->drag_y0 + dy; s->place_fab(); } }), this);
    g_signal_connect(drag, "drag-end", G_CALLBACK(+[](GtkGestureDrag*, double, double, gpointer d) {
      auto* s = static_cast<Impl*>(d);
      if (s->moved) { s->cfg.set("fab_x", std::to_string((int)s->fab_x)); s->cfg.set("fab_y", std::to_string((int)s->fab_y)); }
      else s->open_panel(); }), this);
    gtk_widget_add_controller(fab, GTK_EVENT_CONTROLLER(drag));
    gtk_overlay_add_overlay(overlay, fab);
    gtk_widget_set_visible(fab, FALSE);

    // ---- chat panel ----
    panel = gtk_box_new(GTK_ORIENTATION_VERTICAL, 6);
    gtk_widget_set_halign(panel, GTK_ALIGN_FILL);
    gtk_widget_set_valign(panel, GTK_ALIGN_END);
    gtk_widget_set_size_request(panel, -1, 340);
    gtk_widget_add_css_class(panel, "card");
    gtk_widget_set_margin_start(panel, 12); gtk_widget_set_margin_end(panel, 12); gtk_widget_set_margin_bottom(panel, 12);
    GtkWidget* head = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 6);
    GtkWidget* title = gtk_label_new("OrionX AI");
    gtk_widget_add_css_class(title, "title-4");
    gtk_widget_set_hexpand(title, TRUE); gtk_label_set_xalign(GTK_LABEL(title), 0);
    GtkWidget* gear = gtk_button_new_from_icon_name("emblem-system-symbolic");
    gtk_widget_set_tooltip_text(gear, "AI settings");
    g_signal_connect_swapped(gear, "clicked", G_CALLBACK(+[](gpointer d) { static_cast<AiUi*>(d)->show_settings(); }), owner);
    GtkWidget* close = gtk_button_new_from_icon_name("window-close-symbolic");
    gtk_widget_set_tooltip_text(close, "Close");
    g_signal_connect_swapped(close, "clicked", G_CALLBACK(+[](gpointer d) {
      auto* s = static_cast<Impl*>(d); gtk_widget_set_visible(s->panel, FALSE); s->update_fab(); }), this);
    gtk_box_append(GTK_BOX(head), title); gtk_box_append(GTK_BOX(head), gear); gtk_box_append(GTK_BOX(head), close);
    gtk_box_append(GTK_BOX(panel), head);
    scroller = gtk_scrolled_window_new();
    gtk_widget_set_vexpand(scroller, TRUE);
    transcript = gtk_text_view_new();
    gtk_text_view_set_editable(GTK_TEXT_VIEW(transcript), FALSE);
    gtk_text_view_set_wrap_mode(GTK_TEXT_VIEW(transcript), GTK_WRAP_WORD_CHAR);
    gtk_text_view_set_cursor_visible(GTK_TEXT_VIEW(transcript), FALSE);
    gtk_scrolled_window_set_child(GTK_SCROLLED_WINDOW(scroller), transcript);
    gtk_box_append(GTK_BOX(panel), scroller);
    GtkWidget* chips = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 6);
    const char* chip[][2] = {{"Summarise page", "Summarise the page I am currently viewing."},
                             {"Key points", "List the key points of the current page as bullets."},
                             {"What is this site?", "Tell me what this website is and whether anything looks suspicious."}};
    for (auto& c : chip) {
      GtkWidget* b = gtk_button_new_with_label(c[0]);
      g_object_set_data(G_OBJECT(b), "task", (gpointer)c[1]);
      g_signal_connect(b, "clicked", G_CALLBACK(on_chip), this);
      gtk_box_append(GTK_BOX(chips), b);
    }
    gtk_box_append(GTK_BOX(panel), chips);
    GtkWidget* row = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 6);
    entry = gtk_entry_new();
    gtk_widget_set_hexpand(entry, TRUE);
    gtk_entry_set_placeholder_text(GTK_ENTRY(entry), "Ask, or tell it what to do in the browser");
    g_signal_connect(entry, "activate", G_CALLBACK(on_send), this);
    send_btn = gtk_button_new_with_label("Send");
    gtk_widget_add_css_class(send_btn, "suggested-action");
    g_signal_connect(send_btn, "clicked", G_CALLBACK(on_send), this);
    gtk_box_append(GTK_BOX(row), entry); gtk_box_append(GTK_BOX(row), send_btn);
    gtk_box_append(GTK_BOX(panel), row);
    gtk_overlay_add_overlay(overlay, panel);
    gtk_widget_set_visible(panel, FALSE);
    append("Ask a question about the page you are on, or tell me what to do. I ask before each browser action unless you changed that in AI settings.");
  }
  void place_fab() {
    int w = gtk_widget_get_width(GTK_WIDGET(overlay)), h = gtk_widget_get_height(GTK_WIDGET(overlay));
    if (fab_x < 0 || fab_y < 0) { fab_x = (w > 0 ? w : 1000) - kFabSize - 20; fab_y = (h > 0 ? h : 700) - kFabSize - 90; }
    if (w > 0) fab_x = std::clamp(fab_x, 0.0, (double)(w - kFabSize));
    if (h > 0) fab_y = std::clamp(fab_y, 0.0, (double)(h - kFabSize));
    gtk_widget_set_margin_start(fab, (int)fab_x);
    gtk_widget_set_margin_top(fab, (int)fab_y);
  }
  void open_panel() {
    if (bridge->is_private()) return;
    gtk_widget_set_visible(panel, TRUE);
    gtk_widget_set_visible(fab, FALSE);
    gtk_widget_grab_focus(entry);
  }
};

AiUi::AiUi(GtkOverlay* overlay, BrowserBridge* bridge) : d(new Impl(this, overlay, bridge)) {
  provider_ = d->provider();
  d->build();
  d->update_fab();
}
AiUi::~AiUi() { d->assistant->stop(); }
void AiUi::refresh_visibility() {
  provider_ = d->provider();
  if (d->bridge->is_private()) { d->assistant->stop(); gtk_widget_set_visible(d->panel, FALSE); }
  d->update_fab();
}

// ---------- settings window ----------
void AiUi::show_settings() {
  Impl* impl = d.get();
  GtkWidget* win = gtk_window_new();
  gtk_window_set_title(GTK_WINDOW(win), "OrionX AI assistant");
  gtk_window_set_transient_for(GTK_WINDOW(win), impl->bridge->window());
  gtk_window_set_modal(GTK_WINDOW(win), TRUE);
  gtk_window_set_default_size(GTK_WINDOW(win), 460, 560);
  GtkWidget* scroll = gtk_scrolled_window_new();
  GtkWidget* box = gtk_box_new(GTK_ORIENTATION_VERTICAL, 10);
  for (auto setter : {gtk_widget_set_margin_start, gtk_widget_set_margin_end, gtk_widget_set_margin_top, gtk_widget_set_margin_bottom}) setter(box, 16);
  auto label = [&](const char* t, bool head) {
    GtkWidget* l = gtk_label_new(t); gtk_label_set_xalign(GTK_LABEL(l), 0);
    if (head) gtk_widget_add_css_class(l, "heading");
    else gtk_widget_add_css_class(l, "dim-label");
    gtk_label_set_wrap(GTK_LABEL(l), TRUE);
    gtk_box_append(GTK_BOX(box), l); return l;
  };
  label("Uses your own API key and talks directly to the provider. OrionX has no server. The key is kept in your desktop keyring. Not available in private windows.", false);

  label("Provider", true);
  GtkStringList* names = gtk_string_list_new(nullptr);
  for (Provider p : kProviders) gtk_string_list_append(names, provider_name(p));
  GtkWidget* prov = gtk_drop_down_new(G_LIST_MODEL(names), nullptr);
  gtk_drop_down_set_selected(GTK_DROP_DOWN(prov), (guint)impl->provider());
  gtk_box_append(GTK_BOX(box), prov);

  label("API key", true);
  GtkWidget* status = label("", false);
  GtkWidget* keyentry = gtk_password_entry_new();
  gtk_password_entry_set_show_peek_icon(GTK_PASSWORD_ENTRY(keyentry), TRUE);
  gtk_box_append(GTK_BOX(box), keyentry);
  GtkWidget* krow = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 6);
  GtkWidget* save = gtk_button_new_with_label("Save and verify");
  GtkWidget* rm = gtk_button_new_with_label("Remove key");
  gtk_box_append(GTK_BOX(krow), save); gtk_box_append(GTK_BOX(krow), rm);
  gtk_box_append(GTK_BOX(box), krow);

  label("Model (fetched from the provider)", true);
  GtkWidget* model = gtk_combo_box_text_new_with_entry();
  gtk_box_append(GTK_BOX(box), model);

  struct Ctx { Impl* impl; AiUi* ui; GtkWidget *prov, *status, *keyentry, *model; };
  auto* ctx = new Ctx{impl, this, prov, status, keyentry, model};
  g_object_set_data_full(G_OBJECT(win), "ctx", ctx, [](gpointer p) { delete static_cast<Ctx*>(p); });

  static auto sync = [](Ctx* c) {
    Provider p = kProviders[gtk_drop_down_get_selected(GTK_DROP_DOWN(c->prov))];
    std::string key = load_key(p);
    bool v = c->impl->verified(p);
    gtk_label_set_text(GTK_LABEL(c->status), key.empty() ? "Not set" : v ? "Verified. The AI button is available." : "Saved but not verified");
    gtk_combo_box_text_remove_all(GTK_COMBO_BOX_TEXT(c->model));
    gtk_combo_box_text_append_text(GTK_COMBO_BOX_TEXT(c->model), c->impl->model(p).c_str());
    gtk_combo_box_set_active(GTK_COMBO_BOX(c->model), 0);
  };
  sync(ctx);
  g_signal_connect(prov, "notify::selected", G_CALLBACK(+[](GObject*, GParamSpec*, gpointer d) {
    auto* c = static_cast<Ctx*>(d);
    c->impl->cfg.set("provider", std::to_string(gtk_drop_down_get_selected(GTK_DROP_DOWN(c->prov))));
    sync(c); c->ui->refresh_visibility(); }), ctx);
  g_signal_connect(model, "changed", G_CALLBACK(+[](GtkComboBox* cb, gpointer d) {
    auto* c = static_cast<Ctx*>(d);
    gchar* t = gtk_combo_box_text_get_active_text(GTK_COMBO_BOX_TEXT(cb));
    if (t && *t) c->impl->cfg.set(std::string("model_") + provider_id(kProviders[gtk_drop_down_get_selected(GTK_DROP_DOWN(c->prov))]), t);
    g_free(t); }), ctx);
  g_signal_connect(save, "clicked", G_CALLBACK(+[](GtkButton*, gpointer d) {
    auto* c = static_cast<Ctx*>(d);
    Provider p = kProviders[gtk_drop_down_get_selected(GTK_DROP_DOWN(c->prov))];
    std::string key = gtk_editable_get_text(GTK_EDITABLE(c->keyentry));
    if (key.empty()) key = load_key(p);
    if (key.empty()) { gtk_label_set_text(GTK_LABEL(c->status), "Paste a key first"); return; }
    if (!save_key(p, key)) { gtk_label_set_text(GTK_LABEL(c->status), "Could not store the key in the desktop keyring"); return; }
    gtk_editable_set_text(GTK_EDITABLE(c->keyentry), "");
    c->impl->cfg.set_flag(std::string("verified_") + provider_id(p), false);
    gtk_label_set_text(GTK_LABEL(c->status), "Checking key…");
    struct R { Ctx* c; Provider p; bool ok; std::string err; std::vector<std::string> models; };
    std::thread([c, p, key]() {
      std::string err;
      auto models = list_models(p, key, &err);
      g_idle_add([](gpointer r) -> gboolean {
        std::unique_ptr<R> rr(static_cast<R*>(r));
        Ctx* c = rr->c;
        c->impl->cfg.set_flag(std::string("verified_") + provider_id(rr->p), rr->ok);
        gtk_label_set_text(GTK_LABEL(c->status), rr->ok ? "Key verified. The AI button is now available." : ("Key not accepted: " + rr->err).c_str());
        if (rr->ok) {
          gtk_combo_box_text_remove_all(GTK_COMBO_BOX_TEXT(c->model));
          std::string cur = c->impl->model(rr->p); int active = 0, i = 0;
          for (auto& m : rr->models) { gtk_combo_box_text_append_text(GTK_COMBO_BOX_TEXT(c->model), m.c_str()); if (m == cur) active = i; i++; }
          gtk_combo_box_set_active(GTK_COMBO_BOX(c->model), active);
        }
        c->ui->refresh_visibility();
        return G_SOURCE_REMOVE;
      }, new R{c, p, !models.empty(), err, models});
    }).detach(); }), ctx);
  g_signal_connect(rm, "clicked", G_CALLBACK(+[](GtkButton*, gpointer d) {
    auto* c = static_cast<Ctx*>(d);
    Provider p = kProviders[gtk_drop_down_get_selected(GTK_DROP_DOWN(c->prov))];
    clear_key(p); c->impl->cfg.set_flag(std::string("verified_") + provider_id(p), false);
    sync(c); c->ui->refresh_visibility(); }), ctx);

  label("Action permissions", true);
  label("Ask: you approve each action. Block: never allowed. Always allow: runs without asking, so only use it if you trust the pages you visit (a page could try to steer the assistant).", false);
  auto perm_row = [&](const std::string& tool, const char* title) {
    GtkWidget* r = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 8);
    GtkWidget* l = gtk_label_new(title); gtk_widget_set_hexpand(l, TRUE); gtk_label_set_xalign(GTK_LABEL(l), 0);
    GtkStringList* ms = gtk_string_list_new(kModeNames);
    GtkWidget* dd = gtk_drop_down_new(G_LIST_MODEL(ms), nullptr);
    if (tool != "*") gtk_drop_down_set_selected(GTK_DROP_DOWN(dd), (guint)impl->cfg.num("mode_" + tool, 0));
    g_object_set_data_full(G_OBJECT(dd), "tool", g_strdup(tool.c_str()), g_free);
    g_object_set_data(G_OBJECT(dd), "impl", impl);
    g_signal_connect(dd, "notify::selected", G_CALLBACK(+[](GObject* o, GParamSpec*, gpointer) {
      auto* im = static_cast<Impl*>(g_object_get_data(o, "impl"));
      std::string t = (const char*)g_object_get_data(o, "tool");
      int m = (int)gtk_drop_down_get_selected(GTK_DROP_DOWN(o));
      if (t == "*") { for (auto& n : kToolNames) im->cfg.set("mode_" + n, std::to_string(m)); }
      else im->cfg.set("mode_" + t, std::to_string(m)); }), nullptr);
    gtk_box_append(GTK_BOX(r), l); gtk_box_append(GTK_BOX(r), dd); gtk_box_append(GTK_BOX(box), r);
  };
  perm_row("*", "All actions");
  for (auto& t : kToolNames) perm_row(t, t.c_str());

  gtk_scrolled_window_set_child(GTK_SCROLLED_WINDOW(scroll), box);
  gtk_window_set_child(GTK_WINDOW(win), scroll);
  gtk_window_present(GTK_WINDOW(win));
}

}  // namespace orionx::ai
