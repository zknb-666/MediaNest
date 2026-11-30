package com.juying.medianest.data;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;

import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.data.store.PrefsAccountRepository;
import com.juying.medianest.domain.port.MediaApi;

import java.util.List;

public class ProviderHttpAbInstrumentationTest extends Instrumentation {
    private Bundle arguments;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        this.arguments = arguments;
        start();
    }

    @Override
    public void onStart() {
        String selector = arguments == null ? "" : arguments.getString("class", "");
        int separator = selector.indexOf('#');
        String className = separator < 0 ? selector : selector.substring(0, separator);
        String methodName = separator < 0 ? "" : selector.substring(separator + 1);
        if (!className.isEmpty() && !getClass().getName().equals(className)) {
            finish(Activity.RESULT_CANCELED, failure("InvalidTestClass"));
            return;
        }
        try {
            if (methodName.isEmpty()) {
                testJellyfinControlPlane();
                testFnosControlPlane();
            } else if ("testJellyfinControlPlane".equals(methodName)) {
                testJellyfinControlPlane();
            } else if ("testFnosControlPlane".equals(methodName)) {
                testFnosControlPlane();
            } else if ("testStreamFraming".equals(methodName)) {
                testStreamFraming();
            } else {
                throw new IllegalArgumentException("unknown test method");
            }
            finish(Activity.RESULT_OK, new Bundle());
        } catch (Exception e) {
            finish(Activity.RESULT_CANCELED, failure(statusOf(e)));
        }
    }

    private static Bundle failure(String status) {
        Bundle result = new Bundle();
        result.putString("shortMsg", status);
        return result;
    }

    public void testJellyfinControlPlane() throws Exception {
        run("jellyfin", "JELLYFIN");
    }

    public void testFnosControlPlane() throws Exception {
        run("fnos", "FNOS");
    }

    public void testStreamFraming() throws Exception {
        CapturingInstrumentation capture = new CapturingInstrumentation();
        java.lang.reflect.Method report = ProviderHttpAbInstrumentationTest.class.getDeclaredMethod(
                "report", String.class, String.class, String.class, long.class);
        report.setAccessible(true);
        report.invoke(capture, "jellyfin", "verify", "ok", System.nanoTime());
        String stream = capture.status == null ? null : capture.status.getString("stream");
        if (stream == null || !stream.endsWith("\n")) {
            throw new IllegalStateException("CSV stream missing newline");
        }
        if (capture.code < 0) {
            throw new IllegalStateException("measurement status must be non-negative");
        }
    }

    private static final class CapturingInstrumentation extends ProviderHttpAbInstrumentationTest {
        private int code;
        private Bundle status;

        @Override
        public void sendStatus(int code, Bundle status) {
            this.code = code;
            this.status = status;
        }
    }

    private void run(String provider, String mode) throws Exception {
        long setupStart = System.nanoTime();
        ServerConfig cfg;
        MediaApi api;
        try {
            cfg = account(mode);
            api = MediaApiFactory.create(cfg);
        } catch (Exception e) {
            report(provider, "setup", statusOf(e), setupStart);
            return;
        }
        timed(provider, "verify", new Operation() {
            public void run() throws Exception {
                api.verify(cfg);
            }
        });
        timed(provider, "list", new Operation() {
            public void run() throws Exception {
                api.listMedia(cfg, false, 20);
            }
        });
        timed(provider, "detail", new Operation() {
            public void run() throws Exception {
                List<MediaItem> items = api.listMedia(cfg, false, 1);
                if (items.isEmpty()) throw new IllegalStateException("empty media list");
                api.loadDetail(cfg, items.get(0));
            }
        });
    }

    private ServerConfig account(String mode) {
        List<ServerConfig> accounts = new PrefsAccountRepository(getTargetContext()).load();
        for (ServerConfig cfg : accounts) {
            if (mode.equalsIgnoreCase(cfg.apiMode)) return cfg;
        }
        throw new IllegalStateException("login required for provider " + mode);
    }

    private void timed(String provider, String operation, Operation action) {
        long start = System.nanoTime();
        String status = "ok";
        try {
            action.run();
        } catch (Exception e) {
            status = statusOf(e);
        }
        report(provider, operation, status, start);
    }

    private static String statusOf(Exception exception) {
        String name = exception.getClass().getSimpleName();
        return name.length() == 0 ? "Exception" : name;
    }

    private void report(String provider, String operation, String status, long start) {
        long elapsed = (System.nanoTime() - start) / 1000000L;
        String row = "ab," + provider + "," + operation + "," + status + "," + elapsed;
        System.out.println(row);
        Bundle result = new Bundle();
        result.putString("stream", row + "\n");
        sendStatus(1, result);
    }

    private interface Operation {
        void run() throws Exception;
    }
}
