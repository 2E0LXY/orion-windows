import re
import unittest
from pathlib import Path

APP = Path(__file__).resolve().parents[1]
JAVA = APP / "app/src/main/java/uk/community/orion"
DM = JAVA / "dm"
MAIN = (JAVA / "MainActivity.java").read_text(encoding="utf-8")
MANIFEST = (APP / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
GRADLE = (APP / "app/build.gradle").read_text(encoding="utf-8")


def dm(name):
    return (DM / name).read_text(encoding="utf-8")


class DownloadManagerContract(unittest.TestCase):
    def test_engine_classes_exist(self):
        for name in ["SegmentedDownload", "Throttle", "Quota", "Net", "NetConfig", "Source", "HttpSource", "FtpSource",
                     "SftpSource", "Metalink", "Grabber", "Spider", "UrlRefresher", "Streams", "PieceDownloader",
                     "Muxer", "TorrentEngine", "Checksum", "Categoriser", "Archives", "SafetyCheck", "DownloadCore",
                     "DownloadService", "ScheduleReceiver", "Store", "Secrets", "Publisher", "DmSettings"]:
            self.assertTrue((DM / f"{name}.java").exists(), name)

    def test_dependencies_are_declared_and_arm64_only(self):
        self.assertIn("com.frostwire:jlibtorrent:1.2.0.18", GRADLE)
        self.assertIn("com.frostwire:jlibtorrent-android-arm64:1.2.0.18", GRADLE)
        self.assertIn("com.github.mwiede:jsch:", GRADLE)
        self.assertNotIn("jlibtorrent-android-arm:", GRADLE)
        self.assertNotIn("jlibtorrent-android-x86", GRADLE)

    def test_manifest_declares_service_receiver_and_link_handlers(self):
        self.assertIn('android:name=".dm.DownloadService"', MANIFEST)
        self.assertIn('android:foregroundServiceType="dataSync"', MANIFEST)
        self.assertIn("android.permission.FOREGROUND_SERVICE_DATA_SYNC", MANIFEST)
        self.assertIn("android.permission.POST_NOTIFICATIONS", MANIFEST)
        self.assertIn('android:name=".dm.ScheduleReceiver" android:exported="false"', MANIFEST)
        self.assertIn('<data android:scheme="magnet"/>', MANIFEST)
        self.assertIn("application/x-bittorrent", MANIFEST)
        self.assertNotIn("MANAGE_EXTERNAL_STORAGE", MANIFEST)

    def test_browser_hands_downloads_to_the_manager(self):
        self.assertIn("DownloadsUi.addDownload(this,url,disposition,mime,currentPageUrl(),cookieFor(url),pageUserAgent(),privateTab())", MAIN)
        self.assertIn("DownloadsUi.fillRows(this,list)", MAIN)
        self.assertIn("DownloadsUi.interceptUrl(MainActivity.this", MAIN)
        self.assertIn("DownloadsUi.sniff(request.getUrl().toString())", MAIN)
        self.assertIn('"magnet".equalsIgnoreCase(uri.getScheme())', MAIN)

    def test_cookies_are_inherited_from_webview_and_never_from_private_gecko(self):
        self.assertIn("CookieManager.getInstance().getCookie(url)", MAIN)
        self.assertIn('String cookieFor(String url){try{return geckoActive?""', MAIN)
        self.assertIn("boolean privateTab(){return geckoActive&&geckoIncognito;}", MAIN)

    def test_hamburger_menu_exposes_download_tools(self):
        menu = MAIN[MAIN.index(" void addressMenu(){"):MAIN.index("\n", MAIN.index(" void addressMenu(){"))]
        for label in ["Downloads", "Add download link", "Grab links from this page", "Detected media", "Download settings"]:
            self.assertIn(label, menu)
        self.assertIn('"Open address"', menu)

    def test_privacy_secrets_sealed_private_items_not_persisted_history_cleared(self):
        store = dm("Store.java")
        for field in ['"cookie"', '"password"', '"token"']:
            self.assertIn(field, store)
        self.assertIn("if (d.ephemeral) continue;", store)
        self.assertIn("AndroidKeyStore", dm("Secrets.java"))
        self.assertIn("never fall back to storing plaintext", dm("Secrets.java"))
        clear = MAIN[MAIN.index(" void clearBrowsingData(){"):MAIN.index(" @Override public void onBackPressed()")]
        self.assertIn("DownloadCore.get(this).clearHistory()", clear)
        self.assertIn("setPositiveButton(\"Clear\",(d,i)->{DownloadCore.get(this).clearHistory()", clear)
        now = MAIN[MAIN.index(" void clearNormalDataNow(){"):][:120]
        self.assertIn("DownloadCore.get(this).clearHistory()", now)

    def test_cross_host_redirects_drop_credentials_and_cookies(self):
        net = dm("Net.java")
        self.assertIn("boolean sameHost = hostOf(cur).equalsIgnoreCase(origHost);", net)
        self.assertIn("if (!c.cookie.isEmpty() && sameHost)", net)
        self.assertIn("if (sameHost) {", net)
        self.assertIn("Redirect to unsupported scheme", net)

    def test_archive_extraction_blocks_traversal_and_bombs(self):
        arch = dm("Archives.java")
        self.assertIn('if (p.equals("..")) return null;', arch)
        self.assertIn("Archive expands beyond the safety limit", arch)
        self.assertIn("too many entries", arch)

    def test_xml_inputs_reject_entities(self):
        self.assertIn("<!ENTITY", dm("Metalink.java"))
        self.assertIn("<!ENTITY", dm("Streams.java"))

    def test_sftp_pins_host_keys_and_ftp_ignores_advertised_address(self):
        self.assertIn("setKnownHosts", dm("SftpSource.java"))
        self.assertIn('"StrictHostKeyChecking", "ask"', dm("SftpSource.java"))
        self.assertIn("ignore advertised address", dm("FtpSource.java"))

    def test_unsupported_protocols_are_reported_honestly(self):
        core = dm("DownloadCore.java")
        self.assertIn("RTMP needs a native media library that is not bundled yet", core)
        self.assertIn("RTSP recording needs a native media library that is not bundled yet", core)
        self.assertIn("DRM-protected", dm("Streams.java"))
        self.assertIn("Live streams are not supported", core)

    def test_resume_refresh_mirrors_and_throttle_are_wired(self):
        seg = dm("SegmentedDownload.java")
        for needle in ["refreshOnce()", "badSources", "global.acquire(n)", "own.acquire(n)", "Quota.exhausted()", "MIN_SPLIT"]:
            self.assertIn(needle, seg)
        self.assertIn("If-Range", dm("Net.java"))
        self.assertIn("UrlRefresher.refresh(x)", dm("DownloadCore.java"))

    def test_post_actions_do_not_claim_antivirus_or_power_off(self):
        post = dm("DmPost.java")
        self.assertIn("Safety check", post)
        self.assertNotIn("Shut down", post)
        self.assertIn("NOT an antivirus", dm("SafetyCheck.java"))

    def test_boot_screen_uses_the_orionx_logo(self):
        self.assertTrue((APP / "app/src/main/res/drawable-nodpi/orionx_boot.webp").exists())
        self.assertIn("R.drawable.orionx_boot", MAIN)
        self.assertIn("if(saved==null&&!secondary&&!bootShown){bootShown=true;showBootSplash();}", MAIN)
        self.assertIn('android:theme="@style/OrionBoot"', MANIFEST)
        styles = (APP / "app/src/main/res/values/styles.xml").read_text(encoding="utf-8")
        self.assertIn("@drawable/orionx_boot_window", styles)
        self.assertIn("windowSplashScreenBackground", (APP / "app/src/main/res/values-v31/styles.xml").read_text(encoding="utf-8"))
        self.assertIn("OrionX Ultimate Browser", MAIN)

    def test_unit_tests_cover_the_engine(self):
        tests = APP / "app/src/test/java/uk/community/orion/dm"
        text = "".join(p.read_text(encoding="utf-8") for p in tests.glob("*.java"))
        for needle in ["recoversFromDroppedConnections", "refreshesExpiredLink", "failsOverToMirror", "pauseThenResumeFromPersistedSegments",
                       "throttleLimitsThroughput", "metalinkV4", "pieceDownloaderOrdersDecryptsAndResumes", "zipExtractsAndBlocksTraversal", "dashTemplateWithTimelineAndNumbers"]:
            self.assertIn(needle, text)


if __name__ == "__main__":
    unittest.main()
