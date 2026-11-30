"""Source-level UI regression guards; Android compilation and device checks are separate gates."""
import pathlib
import unittest

APP = pathlib.Path(__file__).resolve().parents[1]
SOURCE = (APP / "app/src/main/java/uk/community/orion/MainActivity.java").read_text(encoding="utf-8")
DNS = (APP / "app/src/main/java/uk/community/orion/DnsSettings.java").read_text(encoding="utf-8")
MANIFEST = (APP / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
WEATHER = (APP / "app/src/main/java/uk/community/orion/HomeWeather.java").read_text(encoding="utf-8")


def method(name, next_name):
    begin = SOURCE.index(name)
    end = SOURCE.index(next_name, begin)
    return SOURCE[begin:end]


class OrionUiContract(unittest.TestCase):
    def test_cloudflare_is_gecko_default_and_applied(self):
        self.assertIn('PREF_PROVIDER="dns_provider"', DNS)
        self.assertIn('prefs.getInt(PREF_PROVIDER,1)', DNS)
        self.assertIn('CLOUDFLARE="https://cloudflare-dns.com/dns-query"', DNS)
        self.assertIn('setTrustedRecursiveResolverUri(url)', DNS)
        self.assertIn('setTrustedRecursiveResolverMode(', DNS)
        self.assertIn('DnsSettings.applyToGecko(geckoRuntime,getPreferences(0));', SOURCE)

    def test_webview_dns_is_honest_and_android_managed(self):
        self.assertIn('WebView follows Android settings', DNS)
        self.assertIn('PRIVATE_DNS_SETTINGS', DNS)
        self.assertIn('per-WebView DNS are not available', DNS)
        self.assertIn('ACCESS_NETWORK_STATE', MANIFEST)

    def test_ipv4_and_ipv6_are_actually_probed(self):
        self.assertIn('LinkProperties', DNS)
        self.assertIn('Inet6Address', DNS)
        self.assertIn('new String[]{IPV4[p],IPV6[p]}', DNS)
        self.assertIn('socket.connect(InetAddress.getByName(ip),53)', DNS)
        self.assertIn('append(probe(ip))', DNS)
        self.assertNotIn('probe("1.1.1.1")', DNS)
        self.assertIn('queryDns(endpoint,1)', DNS)
        self.assertIn('queryDns(endpoint,28)', DNS)
        self.assertIn('application/dns-message', DNS)

    def test_webview_dns_vpn_requires_android_consent_and_scopes_traffic(self):
        vpn = (APP / "app/src/main/java/uk/community/orion/OrionDnsVpnService.java").read_text(encoding="utf-8")
        self.assertIn('OrionDnsVpnService', MANIFEST)
        self.assertIn('android.permission.BIND_VPN_SERVICE', MANIFEST)
        self.assertIn('android.permission.FOREGROUND_SERVICE_SPECIAL_USE', MANIFEST)
        self.assertIn('VpnService.prepare(a)', DNS)
        self.assertIn('DNS_VPN_REQUEST', SOURCE)
        self.assertIn('if(result==RESULT_OK)startDnsVpn()', SOURCE)
        self.assertIn('builder.addAllowedApplication(getPackageName())', vpn)
        self.assertIn('.addRoute("10.203.0.53",32)', vpn)
        self.assertIn('.addRoute("fd70::53",128)', vpn)
        self.assertIn('network.openConnection(new URL(doh))', vpn)
        self.assertIn('connection.setRequestMethod("POST")', vpn)
        self.assertIn('application/dns-message', vpn)
        self.assertIn('ACTION_STOP', vpn)
        self.assertIn('onRevoke()', vpn)
        self.assertIn('if(tunnel==fd)', vpn)
        self.assertIn('Local DNS VPN', DNS)

    def test_custom_secure_dns_rejects_insecure_protocols(self):
        self.assertIn('"https".equalsIgnoreCase(u.getScheme())', DNS)
        self.assertIn('u.getUserInfo()==null', DNS)
        self.assertIn('validDoh(url)', DNS)
        self.assertIn('TRR_MODE_ONLY', DNS)
        self.assertIn('TRR_MODE_FIRST', DNS)

    def test_boot_overlay_is_completely_removed(self):
        self.assertNotIn("showStartup()", SOURCE)
        self.assertNotIn("StartupView", SOURCE)
        self.assertNotIn("Replay boot animation", SOURCE)
        self.assertNotIn("Replay launch animation", SOURCE)
        oncreate = method("public void onCreate(Bundle b)", "String installedVersion()")
        self.assertIn("newTab();", oncreate)
        self.assertNotIn("newTab();showStartup();", oncreate)

    def test_shared_native_home_weather_card(self):
        home = method("void showHome(boolean gecko)", "class GeckoMark")
        self.assertIn("HomeWeather.attach(this,weatherHost)", home)
        self.assertIn("logo.setImageResource(R.drawable.orionx_header)", home)
        self.assertIn('powered.setText("Powered by GeckoView")', home)
        self.assertIn("homeWeather.dispose()", SOURCE)
        self.assertIn("HomeWeather.settings(this)", SOURCE)
        self.assertIn("if(code==HomeWeather.LOCATION_REQUEST)", SOURCE)
        self.assertIn("requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}", WEATHER)
        self.assertIn("LocationManager.NETWORK_PROVIDER", WEATHER)
        self.assertIn("Choose a town", WEATHER)
        self.assertIn("geocoding-api.open-meteo.com", WEATHER)
        self.assertIn("api.open-meteo.com/v1/ecmwf", WEATHER)
        self.assertIn("forecast_days=5", WEATHER)
        self.assertIn("timeformat=unixtime", WEATHER)
        self.assertIn("CACHE_TTL_MS=90L*60*1000", WEATHER)
        self.assertIn("ECMWF IFS", WEATHER)
        self.assertIn("static final class WeatherIcon extends View", WEATHER)
        self.assertIn("Math.round(location.getLatitude()*100.0)/100.0", WEATHER)
        self.assertIn("void dispose()", WEATHER)

    def test_gecko_permissions_are_connected_and_described(self):
        gecko = method("void openGecko()", "void closeGecko()")
        self.assertIn("session.setPermissionDelegate(", gecko)
        self.assertIn("onAndroidPermissionsRequest(", gecko)
        self.assertIn("onContentPermissionRequest(", gecko)
        self.assertIn("onMediaPermissionRequest(", gecko)
        self.assertIn("geckoSecureOrigin(uri)", gecko)
        self.assertIn("cb.reject()", gecko)
        permissions = method("void sitePermissions()", "void clearBrowsingData()")
        self.assertIn("apply to both engines", permissions)
        self.assertNotIn("permission management is not yet integrated", permissions)
        self.assertIn("GeckoView uses its own cookie controls", permissions)

    def test_start_page_shared_between_webview_and_geckoview(self):
        layout = method("void showHome(boolean gecko)", "class GeckoMark")
        self.assertIn("logo.setImageResource(R.drawable.orionx_header)", layout)
        self.assertNotIn("PRIVATE BROWSER", layout)
        self.assertIn('instruction.setText("Search or enter an address below.")', layout)
        self.assertIn('powered.setText("Powered by GeckoView")', layout)
        self.assertIn("if(gecko)", layout)
        self.assertIn("homeOverlay=page", layout)
        webview = method("void home(WebView w)", "WebView current()")
        self.assertIn("homeTabs.add(w)", webview)
        self.assertIn("showHome(false)", webview)
        self.assertNotIn("loadDataWithBaseURL", webview)

    def test_gecko_opens_orion_home_not_google(self):
        gecko = method("void openGecko()", "void closeGecko()")
        self.assertIn("boolean openAtHome=", gecko)
        self.assertIn("if(initial==null)showHome(true)", gecko)
        self.assertNotIn("https://www.google.com/", gecko)
        self.assertIn("content.addView(geckoView", gecko)
        self.assertIn("geckoView.setSession(session)", gecko)
        self.assertNotIn("new Dialog(", gecko)
        home = method("void homeActive()", "void hideHome()")
        self.assertIn("showHome(true)", home)
        self.assertIn("home(current())", home)
        self.assertNotIn("loadUri", home)

    def test_home_is_removed_when_navigating(self):
        load = method("void loadGeckoUrl(String url)", "Button geckoButton(")
        self.assertIn("hideHome()", load)
        self.assertIn("homeTabs.remove(w)", load)
        self.assertIn("geckoSession.loadUri(url)", load)
        navigate = method("void navigate(String raw)", "void newTab()")
        self.assertIn("loadGeckoUrl(url)", navigate)
        self.assertIn("loadWebUrl(current(),url)", navigate)

    def test_gecko_returns_to_webview(self):
        close = method("void closeGecko()", "void geckoGoBack()")
        self.assertIn("geckoView.releaseSession()", close)
        self.assertIn("geckoSession.close()", close)
        self.assertIn("content.addView(current()", close)
        self.assertIn("if(homeTabs.contains(current()))showHome(false)", close)

    def test_navigation_routes_to_active_engine(self):
        navigate = method("void navigate(String raw)", "void newTab()")
        self.assertIn("if(geckoActive&&geckoSession!=null)", navigate)
        self.assertIn("loadGeckoUrl(url)", navigate)
        self.assertIn("loadWebUrl(current(),url)", navigate)

    def test_shared_menu_without_replay(self):
        menu = method("void menu()", "void incognitoExplained()")
        self.assertIn('String[] labels=MENU_TITLES.clone();', menu)
        self.assertIn('labels[1]=geckoActive?"Return to WebView":"Open in GeckoView";', menu)
        self.assertNotIn("Replay boot animation", menu)
        self.assertNotIn('"Privacy and permissions","DNS and network"', menu)
        self.assertIn("readingList()", menu)

    def test_orion_security_button_at_toolbar_right(self):
        oncreate = method("public void onCreate(Bundle b)", "String installedVersion()")
        self.assertIn('Button orionSecurity=button("orion","Orion security and privacy",()->securityPrivacy(),true)', oncreate)
        self.assertIn("getDrawable(R.drawable.orion_icon)", oncreate)
        self.assertIn("orionSecurity.setCompoundDrawables(null,officialOrion,null,null)", oncreate)
        glyph = method("class Glyph extends Drawable", "void updateToolbar()")
        self.assertIn('case "orion":', glyph)
        panel = method("void securityPrivacy()", "void downloadPage(")
        self.assertIn('section(panel,"PRIVATE BROWSING")', panel)
        self.assertIn('settingRow(panel,geckoIncognito?"End Incognito session":"Start Incognito mode"', panel)
        for item in ['section(panel,"TRACKERS AND CONTENT")', 'section(panel,"WEBSITE SECURITY")',
                     'section(panel,"SITE PERMISSIONS")', 'section(panel,"ENCRYPTED DNS AND NETWORK")',
                     'section(panel,"BROWSING DATA")', 'toggle(panel,"Ad blocker (WebView)"',
                     'toggle(panel,"EasyPrivacy domain rules"', 'toggle(panel,"JavaScript (WebView)"',
                     'toggle(panel,"Load images (WebView)"', 'settingRow(panel,"DNS and Secure DNS"',
                     'settingRow(panel,"Camera, microphone and location"',
                     'settingRow(panel,"Clear normal browsing data"']:
            self.assertIn(item, panel)
        settings = method("void settings()", "void startDnsVpn()")
        self.assertNotIn('section(panel,"CONTENT BLOCKING")', settings)
        self.assertNotIn('section(panel,"PRIVACY AND SECURITY")', settings)
        self.assertIn('securityPrivacy()', settings)

    def test_unavailable_controls_are_disabled_and_visibly_grey(self):
        menu = method("void menu()", "void incognitoExplained()")
        self.assertIn("boolean canUsePage=", menu)
        self.assertIn("boolean requiresPage=", menu)
        self.assertIn("button.setEnabled(!unavailable)", menu)
        self.assertIn("button.setTextColor(unavailable?0xff919bab", menu)
        self.assertIn('button.setContentDescription(labels[i]+(unavailable?", unavailable":""))', menu)
        settings = method("void settings()", "void startDnsVpn()")
        self.assertIn('disabledSettingRow(panel,"Sync"', settings)
        self.assertIn('toggle(panel,"Offer to fill saved logins', settings)
        self.assertIn('settingRow(panel,"Extensions (GeckoView only)"', settings)
        self.assertIn('disabledSettingRow(panel,"Orion Connect"', settings)
        self.assertIn('if(geckoIncognito)disabledSettingRow(panel,"Import browser data"', settings)
        self.assertNotIn('settingRow(panel,"Sync"', settings)
        disabled = method("void disabledSettingRow(", "void settingRow(")
        self.assertIn("row.setEnabled(false)", disabled)
        self.assertIn("row.setClickable(false)", disabled)
        self.assertIn("0xff919bab", disabled)
        imports = method("void importBrowserData()", "void pickImport(")
        self.assertIn("position!=5", imports)
        self.assertIn('new java.io.File(getFilesDir(),"imported_passwords.enc").length()>0', imports)
        self.assertIn('"Export passwords · Unavailable (vault empty)"', imports)
        self.assertIn('"Delete stored passwords · Unavailable (vault empty)"', imports)
        self.assertIn("hasImportedPasswords||(position!=2&&position!=3)", imports)
        self.assertIn("setAdapter(options,", imports)
        self.assertIn('"Android Autofill · Unavailable"', imports)
        self.assertNotIn('ACTION_SETTINGS', imports)

    def test_clear_browsing_data_clears_orion_recent_history_too(self):
        clear = method("void clearBrowsingData()", "void onBackPressed()")
        self.assertIn('getPreferences(0).edit().remove("recent_history").apply()', clear)
        self.assertIn('for(WebView w:tabs){w.clearCache(true);w.clearHistory();w.clearFormData();}', clear)
        self.assertIn("cookies.removeAllCookies(removed->{cookies.flush();", clear)
        self.assertIn("if(!isFinishing()&&!isDestroyed())Toast.makeText(", clear)
        self.assertNotIn("removeAllCookies(v->CookieManager.getInstance().flush())", clear)
        history = method("void historyLibrary()", "void readingList()")
        self.assertIn('getPreferences(0).edit().remove("recent_history").apply()', history)
        self.assertIn("for(WebView w:tabs)w.clearHistory()", history)

    def test_cookie_import_waits_for_confirmed_android_writes(self):
        importer = (APP / "app/src/main/java/uk/community/orion/CookieImporter.java").read_text(encoding="utf-8")
        self.assertIn("java.util.function.IntConsumer complete", importer)
        self.assertIn("cm.setCookie(entry.url,entry.header,stored->", importer)
        self.assertIn("Boolean.TRUE.equals(stored)", importer)
        self.assertIn("if(pending.decrementAndGet()==0)", importer)
        self.assertIn("cm.flush();", importer)
        self.assertIn("complete.accept(accepted.get())", importer)
        self.assertIn('CookieImporter.apply(preview,accepted->Toast.makeText(this,"Imported "+accepted+', SOURCE)
        self.assertNotIn("cm.flush();complete.run()", importer)

    def test_private_browser_data_is_excluded_from_backup_and_transfer(self):
        self.assertIn('android:allowBackup="false"', MANIFEST)
        self.assertIn('android:dataExtractionRules="@xml/data_extraction_rules"', MANIFEST)
        rules = (APP / "app/src/main/res/xml/data_extraction_rules.xml").read_text(encoding="utf-8")
        self.assertIn("<cloud-backup>", rules)
        self.assertIn("<device-transfer>", rules)
        for domain in ("root", "file", "database", "sharedpref"):
            self.assertEqual(rules.count(f'<exclude domain="{domain}" path="."/>'), 2)

    def test_lint_named_android_constants(self):
        self.assertNotIn(".setOrientation(1)", SOURCE)
        self.assertNotIn(".setOrientation(1)", DNS)
        self.assertNotIn(",0).show()", SOURCE)
        self.assertIn("Toast.LENGTH_SHORT", SOURCE)
        self.assertIn("LinearLayout.VERTICAL", SOURCE)

    def test_bookmark_import_strips_a_real_utf8_bom(self):
        importer = (APP / "app/src/main/java/uk/community/orion/BookmarkImporter.java").read_text(encoding="utf-8")
        self.assertIn(r'replace("\uFEFF","")', importer)
        self.assertNotIn(r'replace("\\uFEFF","")', importer)

    def test_dns_controls_disabled_without_valid_provider(self):
        self.assertIn('if(!gecko)a.disabledSettingRow(body,"GeckoView DNS fallback"', DNS)
        self.assertIn('if(!gecko&&!vpnActive)a.disabledSettingRow(body,"Local DNS VPN"', DNS)
        self.assertIn('if(!gecko)a.disabledSettingRow(body,"Test selected DoH server"', DNS)

    def test_first_five_grey_actions_have_real_implementations(self):
        menu = method("void menu()", "void incognitoExplained()")
        self.assertIn('labels[2]="Refresh start page"',menu)
        self.assertIn('labels[4]=geckoIncognito?"Save bookmark · Unavailable":"Add bookmark"',menu)
        self.assertIn('labels[9]="Share Orion website"',menu)
        self.assertIn('()->refreshOrReload()',menu)
        self.assertIn('()->saveOrAddBookmark()',menu)
        self.assertIn('()->shareOrionIfHome()',menu)
        self.assertIn('boolean requiresPage=ids[i].equals("find")',menu)
        self.assertIn('boolean engineUnsupported=false;',menu)
        self.assertIn('if(engineUnsupported)labels[i]+=" · WebView only"',menu)
        actions = method("void refreshOrReload()", "void incognitoExplained()")
        self.assertIn('if(homeOverlay!=null){showHome(geckoActive);if(homeWeather!=null&&HomeWeather.enabled(this))homeWeather.refreshSaved();return;}',actions)
        self.assertIn('void refreshSaved()',WEATHER)
        self.assertIn('editBookmark(null,()->Toast.makeText',actions)
        self.assertIn('if(geckoIncognito)return;',actions)
        self.assertIn('send.putExtra(Intent.EXTRA_TEXT,"https://2e0lxy.uk/orion.html")',actions)

    def test_filter_lists_install_on_demand_and_enable_after_success(self):
        panel = method("void securityPrivacy()", "void downloadPage(")
        self.assertIn('new java.io.File(getFilesDir(),"easylist.domains").length()>0', panel)
        self.assertIn('new java.io.File(getFilesDir(),"easyprivacy.domains").length()>0', panel)
        self.assertIn('"Install and enable EasyList domain rules"', panel)
        self.assertIn('"Install and enable EasyPrivacy domain rules"', panel)
        self.assertIn('installFilterList("easylist")', panel)
        self.assertIn('installFilterList("easyprivacy")', panel)
        self.assertIn('getPreferences(0).getBoolean("youtube_ads",true)&&youtubeAd', SOURCE)
        self.assertIn('getPreferences(0).getBoolean("adblock",true)&&AdBlocker.blocks', SOURCE)
        install = method("void installFilterList(String key)", "void updateFilters()")
        self.assertIn('AdBlocker.update(this,key)',install)
        self.assertIn('getPreferences(0).edit().putBoolean(key,true).apply()',install)
        self.assertIn('AdBlocker.load(this,getPreferences(0))',install)
        self.assertIn('if(isFinishing()||isDestroyed())return',install)
        self.assertNotIn('putBoolean(key,true).apply();\n  new Thread',install)

    def test_canonical_orion_branding_and_direct_apk_release(self):
        from pathlib import Path
        icon=(APP/"app/src/main/res/drawable/orion_icon.xml").read_text(encoding="utf-8")
        logo=(APP.parent.parent/"assets/orion-mark.svg").read_text(encoding="utf-8")
        workflow=(APP.parent.parent/".github/workflows/android-prototype.yml").read_text(encoding="utf-8")
        self.assertIn('android:pathData="M8,91 Q21,60 51,45 Q72,35 91,30"', icon)
        self.assertNotIn('android:pathData="M0,0H108V108H0Z"', icon)
        self.assertIn('M8 91 Q21 60 51 45 Q72 35 91 30', logo)
        self.assertIn('fill="none"', logo)
        self.assertIn('R.drawable.orion_icon', SOURCE)
        self.assertIn('android:icon="@mipmap/ic_launcher"', MANIFEST)
        self.assertIn('android:roundIcon="@mipmap/ic_launcher"', MANIFEST)
        adaptive=(APP/"app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").read_text(encoding="utf-8")
        foreground=(APP/"app/src/main/res/drawable/orion_launcher_foreground.xml").read_text(encoding="utf-8")
        monochrome=(APP/"app/src/main/res/drawable/orion_launcher_monochrome.xml").read_text(encoding="utf-8")
        self.assertIn('@android:color/transparent', adaptive)
        self.assertIn('@drawable/orion_launcher_foreground', adaptive)
        self.assertIn('@drawable/orion_launcher_monochrome', adaptive)
        self.assertIn('M79,21 L83,30 L93,34', foreground)
        self.assertIn('M79,21 L83,30 L93,34', monochrome)
        self.assertIn('releases/download/android-latest-test/Orion-Browser-Android-test.apk', (APP/"README.md").read_text(encoding="utf-8"))
        self.assertIn('gh release upload "$latest_tag" Orion-Browser-Android-test.apk Orion-Browser-Android-test.apk.sha256 --clobber', workflow)
        self.assertNotIn('actions/upload-artifact@', workflow)

    def test_no_cache_mode_clears_engine_http_resources(self):
        self.assertIn('s.setCacheMode(getPreferences(0).getBoolean("zero_cache",false)?WebSettings.LOAD_NO_CACHE:WebSettings.LOAD_DEFAULT)', SOURCE)
        self.assertIn('toggle(panel,"No HTTP cache (WebView)","zero_cache",false)', SOURCE)
        self.assertIn('if(key.equals("zero_cache"))applyNoCachePreference(on)', SOURCE)
        self.assertIn('if(enabled)clearResourceCaches(false)', SOURCE)
        self.assertIn('for(WebView w:tabs)w.clearCache(true)', SOURCE)
        self.assertIn('StorageController.ClearFlags.ALL_CACHES', SOURCE)
        self.assertIn('if(getPreferences(0).getBoolean("zero_cache",false))v.clearCache(true)', SOURCE)
        self.assertIn('settingRow(panel,"Clear cached resources now"', SOURCE)
        self.assertIn('if(getPreferences(0).getBoolean("zero_cache",false))clearResourceCaches(false)', SOURCE)

    def test_native_swipe_gestures_and_download_tracking(self):
        parallel = (APP / "app/src/main/java/uk/community/orion/ParallelDownload.java").read_text(encoding="utf-8")
        gestures = method("boolean touchWithin(View view", "void submit()")
        self.assertIn("dispatchTouchEvent(MotionEvent event)", gestures)
        self.assertIn("touchWithin(navigation,touchStartX,touchStartY)", gestures)
        self.assertIn("touchWithin(content,touchStartX,touchStartY)", gestures)
        self.assertIn("pageAtTop()", gestures)
        self.assertIn("else if(action==4)showDownloadPanel()", gestures)
        self.assertIn("else if(action==3)", gestures)
        self.assertIn("if(action==1)", gestures)
        self.assertIn("else if(action==2)", gestures)
        self.assertIn("MotionEvent.ACTION_CANCEL", gestures)
        self.assertIn("session.setScrollDelegate(new org.mozilla.geckoview.GeckoSession.ScrollDelegate()", SOURCE)
        self.assertIn("void showDownloadPanel()", SOURCE)
        self.assertIn("void updateDownloadRows(LinearLayout list)", SOURCE)
        self.assertIn("rememberDownload(downloadId)", SOURCE)
        self.assertIn("manager.query(query)", SOURCE)
        self.assertIn("ParallelDownload.snapshot()", SOURCE)
        self.assertIn("ParallelDownload.cancel()", SOURCE)
        self.assertIn("static volatile State state", parallel)
        self.assertIn("static void cancel()", parallel)
        self.assertNotIn("dialog.setCancelable(false)", parallel)

    def test_incognito_is_a_real_gecko_private_session_and_not_recorded(self):
        gecko = method("void openGecko()", "void closeGecko()")
        self.assertIn('new org.mozilla.geckoview.GeckoSessionSettings.Builder().usePrivateMode(incognito).build()', gecko)
        self.assertIn('void openIncognito()', gecko)
        self.assertIn('if(geckoActive){closeGecko();}', gecko)
        self.assertIn('boolean openAtHome=incognito||', gecko)
        self.assertIn('if(!geckoIncognito)recordVisit(url);', gecko)
        self.assertIn('FLAG_SECURE', gecko)
        close = method("void closeGecko()", "void geckoGoBack()")
        self.assertIn('getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE)', close)
        self.assertIn('geckoIncognito=false;', close)
        self.assertIn('geckoSession.close()', close)
        history = method("void recordVisit(String uri)", "void historyLibrary()")
        self.assertIn('if(geckoIncognito||!allowed(uri))return;', history)
        bookmark = method("void save()", "void bookmarks()")
        self.assertIn('if(geckoIncognito)', bookmark)
        home = method("void showHome(boolean gecko)", "class GeckoMark")
        self.assertIn('if(!geckoIncognito){', home)
        self.assertIn('homeWeather=HomeWeather.attach(this,weatherHost);', home)
        self.assertIn('End Incognito session', home)
        self.assertIn('if(geckoIncognito){originalHome();return;}', SOURCE)
        self.assertIn('else homeTap();', SOURCE)
        self.assertIn('shortcut.setOnLongClickListener(m==0?', SOURCE)
        self.assertIn('if(!geckoActive&&selected>=0&&v==current())', SOURCE)
        self.assertIn('if(!geckoActive&&v==current())navigate(', SOURCE)
        info = method("void incognitoExplained()", "void securityPrivacy()")
        self.assertIn('internet provider', info)
        self.assertIn('fingerprinting', info)
        self.assertIn('normal browser tabs, cookies or history', info)


if __name__ == "__main__":
    unittest.main()

class OrionRecoveryContract(unittest.TestCase):
    PD = (APP / "app/src/main/java/uk/community/orion/ParallelDownload.java").read_text(encoding="utf-8")

    def test_session_writes_are_debounced_and_flushed_on_lifecycle(self):
        self.assertIn("void saveSession(){if(sessionClosed)return;sessionHandler.removeCallbacks(sessionWriter);sessionHandler.postDelayed(sessionWriter,1000);}", SOURCE)
        for hook in ("onPause(){flushSession();", "onStop(){flushSession();", "flushSession();sessionClosed=true;"):
            self.assertIn(hook, SOURCE)

    def test_session_never_serialises_private_gecko_and_has_total_history_budget(self):
        write = method("void writeSession()", "boolean restoreSession()")
        self.assertIn('geckoActive&&!geckoIncognito?"gecko":"webview"', write)
        self.assertIn('if(geckoActive&&!geckoIncognito&&allowed(geckoAddress)){state.put("geckoUrl",geckoAddress);', write)
        self.assertIn("historyBudget", write)

    def test_restore_does_not_double_load_restored_history(self):
        restore = method("void loadLazy(WebView w)", "void writeSession()")
        self.assertIn("w.restoreState(history)!=null)restored=true;", restore)
        self.assertIn("if(!restored)w.loadUrl(url);", restore)

    def test_background_tabs_restore_lazily_and_are_saved_verbatim(self):
        restore = method("boolean restoreSession()", "void originalHome()")
        self.assertIn("lazyTabs.put(w,tab);", restore)
        self.assertNotIn("w.loadUrl(url)", restore)
        self.assertIn("selected=i;loadLazy(current());current().onResume();", SOURCE)
        write = method("void writeSession()", "boolean restoreSession()")
        self.assertIn("items.put(saved);continue;", write)

    def test_download_urls_are_not_persisted_by_orion(self):
        self.assertNotIn('putString("download_url_"', SOURCE)
        self.assertNotIn('putString("download_url_"', self.PD)
        self.assertIn("COLUMN_URI", SOURCE)

    def test_clear_browsing_data_removes_saved_session_and_download_urls(self):
        clear = method("void clearBrowsingData()", "void onBackPressed()")
        self.assertIn("clearSavedSession();", clear)
        saved = method("void clearSavedSession()", "void writeSession()")
        self.assertIn('orion-session.json', saved)
        self.assertIn('key.startsWith("download_url_")', saved)

    def test_parallel_fallback_survives_activity_destruction(self):
        self.assertIn("getApplicationContext()", self.PD)
        self.assertIn("queueStandard(app,url,name,transfer)", self.PD)
        self.assertNotIn("a.getContentResolver()", self.PD)
        self.assertIn("boolean fallbackNeeded=!success&&!transfer.cancelled.get();", self.PD)

    def test_retry_is_not_offered_twice_after_automatic_fallback(self):
        self.assertIn('if(!transfer.status.contains("standard download queued"))downloadAction(list,"Retry using standard download"', SOURCE)


class OrionTestSigningContract(unittest.TestCase):
    def test_updates_use_stable_key_and_channel_tag(self):
        wf=(APP.parents[1]/".github/workflows/android-prototype.yml").read_text(encoding="utf-8")
        self.assertIn("signing/orion-test.jks",wf)
        self.assertIn("ORION_UPDATE_TAG",wf)
        self.assertTrue((APP/"signing/orion-test.jks").exists())
        uc=(APP/"app/src/main/java/uk/community/orion/UpdateChecker.java").read_text(encoding="utf-8")
        self.assertIn("BuildConfig.UPDATE_TAG",uc)


class OrionUpdaterContract(unittest.TestCase):
    UC = (APP / "app/src/main/java/uk/community/orion/UpdateChecker.java").read_text(encoding="utf-8")
    UR = (APP / "app/src/main/java/uk/community/orion/UpdateReceiver.java").read_text(encoding="utf-8")

    def test_banner_is_clickable_and_starts_install_flow(self):
        self.assertIn("updateBanner.setOnClickListener(v->installUpdate());", SOURCE)
        install = SOURCE[SOURCE.index("void installUpdate()"):]
        self.assertIn("canRequestPackageInstalls()", install[:900])
        self.assertIn("Download and install", install)

    def test_checks_are_rate_limited_and_can_be_disabled(self):
        check = method("void checkForUpdates(boolean manual)", "void installUpdate()")
        self.assertIn('getBoolean("update_check",true)', check)
        self.assertIn("5L*60*1000", check)
        self.assertIn('toggle(panel,"Check for Orion updates automatically","update_check",true)', SOURCE)

    def test_manifest_declares_install_permission_and_private_receiver(self):
        self.assertIn("android.permission.REQUEST_INSTALL_PACKAGES", MANIFEST)
        self.assertIn('<receiver android:name=".UpdateReceiver" android:exported="false"/>', MANIFEST)

    def test_download_is_https_github_only_and_checksum_verified_before_commit(self):
        self.assertIn('"https".equals(u.getProtocol())', self.UC)
        self.assertIn("setInstanceFollowRedirects(false)", self.UC)
        self.assertLess(self.UC.index("Checksum mismatch"), self.UC.index("session.commit("))
        self.assertIn("MODE_FULL_INSTALL", self.UC)

    def test_signature_conflict_is_explained(self):
        self.assertIn("STATUS_FAILURE_CONFLICT", self.UR)
        self.assertIn("different key", self.UR)

    def test_release_notes_carry_the_version_code_the_updater_reads(self):
        wf = (APP.parents[1] / ".github/workflows/android-prototype.yml").read_text(encoding="utf-8")
        self.assertIn("versionCode ${GITHUB_RUN_NUMBER}", wf)
        self.assertIn('Pattern.compile("versionCode (\\\\d+)")', self.UC)
class OrionGeckoSessionContract(unittest.TestCase):
    def test_gecko_state_is_captured_only_for_normal_sessions(self):
        i = SOURCE.index("onSessionStateChange")
        block = SOURCE[i:i + 420]
        self.assertIn("geckoIncognito||incognito", block)
        self.assertIn("geckoStateJson=", block)

    def test_gecko_state_is_serialised_only_when_not_private_and_cleared_on_close_and_clear(self):
        write = method("void writeSession()", "boolean restoreSession()")
        self.assertIn('if(geckoActive&&!geckoIncognito&&allowed(geckoAddress)){state.put("geckoUrl",geckoAddress);if(geckoStateJson!=null)state.put("geckoState",geckoStateJson);}', write)
        self.assertIn("geckoActive=false;geckoStateJson=null;", SOURCE)
        clear = method("void clearSavedSession()", "void loadLazy(")
        self.assertIn("geckoStateJson=null;", clear)

    def test_gecko_restore_uses_supported_api_and_falls_back_to_url(self):
        restore = method("boolean restoreGeckoState(", "void closeGecko()")
        self.assertIn("SessionState.fromString(saved)", restore)
        self.assertIn("session.restoreState(state)", restore)
        self.assertIn("if(incognito||!restoreGeckoState(session))session.loadUri(initial);", SOURCE)

    def test_android_auto_parked_app_declared(self):
        self.assertIn('android.intent.category.CAR_LAUNCHER', MANIFEST)
        self.assertNotIn('screenOrientation', MANIFEST)
        self.assertIn('android:resizeableActivity="true"', MANIFEST)

    def test_top_left_hamburger_replaces_go_button(self):
        self.assertIn('button("hamburger","Address menu",()->addressMenu(),false);', SOURCE)
        self.assertNotIn('button("go","Open address"', SOURCE)
        self.assertLess(SOURCE.index('button("hamburger"'), SOURCE.index('address=new EditText(this)'))
        self.assertIn('menu.getMenu().add(0,1,0,"Open address")', SOURCE)
        self.assertIn('IME_ACTION_GO', SOURCE)
