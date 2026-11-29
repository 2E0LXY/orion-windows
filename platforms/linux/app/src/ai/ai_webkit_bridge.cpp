#include "ai_webkit_bridge.h"

#include <json-glib/json-glib.h>
#include <webkit/webkit.h>

#include "window/main_window/main_window.h"
#include "window/orion_webview_tabview_widgets/orion_webview_tab_content.h"

namespace orionx::ai {
namespace {

// Page-side helpers. `a` is the JSON arguments object produced by the model (data, not code).
const char* kClick = R"JS((function(a){var t=a.target||'';var el=null;try{el=document.querySelector(t);}catch(e){}
if(!el){var x=document.evaluate('//*[self::a or self::button or self::input or @role="button"][contains(normalize-space(.),"'+t.replace(/"/g,'')+'") or contains(@value,"'+t.replace(/"/g,'')+'")]',document,null,9,null).singleNodeValue;el=x;}
if(!el)return 'No element found for: '+t;el.scrollIntoView({block:'center'});el.click();return 'Clicked '+(el.tagName||'element');})JS";
const char* kType = R"JS((function(a){var el=null;try{el=document.querySelector(a.target||'');}catch(e){}
if(!el)return 'No input found for: '+a.target;el.focus();el.value=a.text||'';
el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));return 'Typed into '+el.tagName;})JS";
const char* kScroll = R"JS((function(a){var d=a.direction;var h=window.innerHeight*0.8;
if(d==='top')window.scrollTo(0,0);else if(d==='bottom')window.scrollTo(0,document.body.scrollHeight);
else window.scrollBy(0,d==='up'?-h:h);return 'Scrolled '+d+' to '+Math.round(window.scrollY);})JS";
const char* kText = "(function(){return (document.body?document.body.innerText:'').slice(0,15000);})()";

std::string json_string_field(const std::string& json, const char* key) {
  // Minimal safe extraction using GLib's parser.
  JsonParser* p = json_parser_new();
  std::string out;
  if (json_parser_load_from_data(p, json.c_str(), -1, nullptr)) {
    JsonNode* r = json_parser_get_root(p);
    if (r && JSON_NODE_HOLDS_OBJECT(r)) {
      JsonObject* o = json_node_get_object(r);
      if (json_object_has_member(o, key)) { const gchar* s = json_object_get_string_member(o, key); if (s) out = s; }
    }
  }
  g_object_unref(p);
  return out;
}

struct JsCall { std::function<void(std::string)> done; };

void run_js(WebKitWebView* wv, const std::string& script, std::function<void(std::string)> done) {
  webkit_web_view_evaluate_javascript(wv, script.c_str(), -1, nullptr, nullptr, nullptr,
      [](GObject* src, GAsyncResult* res, gpointer d) {
        std::unique_ptr<JsCall> c(static_cast<JsCall*>(d));
        GError* err = nullptr;
        JSCValue* v = webkit_web_view_evaluate_javascript_finish(WEBKIT_WEB_VIEW(src), res, &err);
        std::string out;
        if (err) { out = std::string("Script error: ") + err->message; g_error_free(err); }
        else if (v) { gchar* s = jsc_value_to_string(v); out = s ? s : ""; g_free(s); g_object_unref(v); }
        c->done(out);
      }, new JsCall{std::move(done)});
}

class WebkitBridge : public BrowserBridge {
 public:
  explicit WebkitBridge(MainWindow* w) : win_(w) {
    g_object_add_weak_pointer(G_OBJECT(w), reinterpret_cast<gpointer*>(&win_));
  }
  ~WebkitBridge() override { if (win_) g_object_remove_weak_pointer(G_OBJECT(win_), reinterpret_cast<gpointer*>(&win_)); }
  bool is_private() override { return !win_ || main_window_get_private_mode(win_) == orion::PrivateMode::yes; }
  GtkWindow* window() override { return GTK_WINDOW(win_); }

  void perform(const std::string& tool, const std::string& args, std::function<void(std::string)> done) override {
    if (is_private()) { done("Not available in private windows."); return; }
    OrionWebviewTabContent* content = main_window_get_current_tab_content(win_);
    WebKitWebView* wv = content ? orion_webview_tab_content_get_webview(content) : nullptr;
    if (!wv) { done("No page is open."); return; }
    if (tool == "browser_info" || tool == "tabs") {
      const char* uri = webkit_web_view_get_uri(wv);
      const char* title = webkit_web_view_get_title(wv);
      done(std::string("Current tab: ") + (title ? title : "") + " — " + (uri ? uri : ""));
    } else if (tool == "navigate") {
      std::string url = json_string_field(args, "url");
      if (url.rfind("http://", 0) != 0 && url.rfind("https://", 0) != 0) { done("Only http and https URLs are allowed."); return; }
      webkit_web_view_load_uri(wv, url.c_str());
      done("Navigating to " + url);
    } else if (tool == "back") { webkit_web_view_go_back(wv); done("Went back."); }
    else if (tool == "forward") { webkit_web_view_go_forward(wv); done("Went forward."); }
    else if (tool == "reload") { webkit_web_view_reload(wv); done("Reloading."); }
    else if (tool == "page_text") run_js(wv, kText, done);
    else if (tool == "scroll" || tool == "click" || tool == "type")
      run_js(wv, std::string(tool == "scroll" ? kScroll : tool == "click" ? kClick : kType) + "(" + (args.empty() ? "{}" : args) + ")", done);
    else done("Unknown tool");
  }
 private:
  MainWindow* win_;
};

}  // namespace

std::unique_ptr<BrowserBridge> make_webkit_bridge(MainWindow* window) { return std::make_unique<WebkitBridge>(window); }
}  // namespace orionx::ai
