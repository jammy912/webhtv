package com.fongmi.android.tv.api.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.fongmi.android.tv.bean.Config;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

/**
 * Guards behaviour this fork adds on top of upstream: AES-encrypted sources, and
 * configs that carry a "msg" notice next to usable content. Upstream's own tests
 * stub out the network fetch, so they stay green when either one is lost.
 */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 28)
public class ForkConfigRegressionTest {

    private static final String KEY = "0123456789abcdef0123456789abcdef";
    private static final String IV = "abcdef9876543210";

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private MockWebServer server;

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void tearDown() throws Exception {
        server.shutdown();
    }

    private class TestVodConfig extends VodConfig {
        @Override
        protected File configCacheDir() {
            return temp.getRoot();
        }

        @Override
        protected void prewarmJarAsync(int jarEpoch, String spider) {
        }
    }

    private static String encrypt(String text) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY.getBytes(StandardCharsets.UTF_8), "AES"), new IvParameterSpec(IV.getBytes(StandardCharsets.UTF_8)));
        return Base64.getEncoder().encodeToString(cipher.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    }

    private Config source(int type, String body, boolean encrypted) throws Exception {
        server.enqueue(new MockResponse().setBody(encrypted ? encrypt(body) : body));
        Config config = new Config();
        config.setType(type);
        config.setUrl(server.url("/config.json").toString());
        if (encrypted) {
            config.setAesKey(KEY);
            config.setAesIv(IV);
        }
        return config;
    }

    @Test
    public void vodLoadsEncryptedSource() throws Throwable {
        TestVodConfig vod = new TestVodConfig();
        vod.load(source(0, "{\"sites\":[{\"key\":\"enc\",\"name\":\"Enc\",\"type\":1,\"api\":\"http://127.0.0.1/api\"}]}", true));
        assertTrue(vod.getSites().stream().anyMatch(site -> "enc".equals(site.getKey())));
    }

    @Test
    public void vodAcceptsNoticeNextToSites() throws Throwable {
        TestVodConfig vod = new TestVodConfig();
        vod.load(source(0, "{\"msg\":\"notice\",\"sites\":[{\"key\":\"n\",\"name\":\"N\",\"type\":1,\"api\":\"http://127.0.0.1/api\"}]}", false));
        assertTrue(vod.getSites().stream().anyMatch(site -> "n".equals(site.getKey())));
    }

    @Test
    public void vodStillRejectsMessageOnlyResponse() {
        Exception e = assertThrows(Exception.class, () -> VodConfig.parseAndValidateVodObject("{\"msg\":\"maintenance\"}"));
        assertEquals("maintenance", e.getMessage());
    }

    @Test
    public void liveLoadsEncryptedSourceWithNotice() throws Throwable {
        LiveConfig live = new LiveConfig();
        live.load(source(1, "{\"msg\":\"notice\",\"lives\":[{\"name\":\"EncLive\",\"type\":0,\"url\":\"http://127.0.0.1/live.txt\"}]}", true));
        assertTrue(live.getLives().stream().anyMatch(item -> "EncLive".equals(item.getName())));
    }

    @Test
    public void liveStillRejectsMessageOnlyResponse() throws Exception {
        Config config = source(1, "{\"msg\":\"maintenance\"}", false);
        Exception e = assertThrows(Exception.class, () -> new LiveConfig().load(config));
        assertEquals("maintenance", e.getMessage());
    }
}
