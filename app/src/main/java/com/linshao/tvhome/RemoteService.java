package com.linshao.tvhome;

import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.security.SecureRandom;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;

/**
 * 手机遥控服务：手写 ServerSocket 的极简 HTTP 服务器（零第三方依赖）。
 *
 * 安全边界：
 * - 只绑定电视的局域网 IPv4 地址（无局域网 IP 时只绑 127.0.0.1），
 *   且逐连接校验来源必须是局域网/回环地址，公网来源直接断开；
 * - 默认开启 4 位配对码：手机首次访问输码后下发随机令牌 Cookie
 *   （HttpOnly + SameSite=Strict），之后免输；刷新配对码同时轮换
 *   令牌，旧手机立即失效；配对可在设置里关闭（不建议）；
 * - 配对错误限速：同一 IP 连续错 5 次锁定 60 秒；
 * - 接口只暴露遥控按键、音量、应用启动列表、传字，以及阶段三
 *   桌面 Studio（/studio，可视化编辑 Dock/壁纸/小组件/档案/
 *   屏保，写操作参数白名单校验，见 Studio.java），不暴露文件、
 *   账号或任何敏感信息；请求体/请求头大小有上限，并发有上限；
 *   Studio 写接口额外校验 Origin 与 Host 一致，防跨站请求伪造。
 *
 * 按键注入分三级：桌面在前台直接分发 KeyEvent 给桌面（含其对话框）；
 * 其他应用前台优先走可选的无障碍服务（RemoteKeysService）；
 * 都不行时尝试 input 命令（普通权限大概率被系统拒绝），失败时
 * 在手机页面明确提示开启无障碍。音量走 AudioManager，主页键拉起
 * 本桌面，应用启动走 PackageManager，文字优先无障碍注入输入框、
 * 否则复制到剪贴板并 Toast 提示粘贴。
 */
public class RemoteService extends Service {

    static final int PORT = 9527;

    private static final String PREFS = "tvhome";
    private static final String KEY_ENABLED = "remote_enabled";
    private static final String KEY_PAIR_ENABLED = "remote_pair_enabled";
    private static final String KEY_PAIR_CODE = "remote_pair_code";
    private static final String KEY_TOKEN = "remote_token";
    private static final String COOKIE_NAME = "tvremote";

    private static final int MAX_HEADER_BYTES = 16384;
    private static final int MAX_BODY_BYTES = 65536;
    private static final int MAX_TEXT_CHARS = 2000;
    private static final int PAIR_MAX_FAILS = 5;
    private static final long PAIR_LOCK_MS = 60000L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Semaphore connectionSlots = new Semaphore(8);
    private final Map<String, long[]> pairFails = new HashMap<String, long[]>();

    private volatile boolean running = false;
    private volatile ServerSocket serverSocket;
    private volatile String boundAddress;
    private Thread serverThread;

    // 应用列表缓存（30 秒），避免每次打开页面都扫包
    private List<String[]> cachedApps; // [label, packageName]
    private long cachedAppsAt = 0;

    // ------------------------------------------------------------ 设置存取

    static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
        sync(context);
    }

    static boolean isPairEnabled(Context context) {
        return prefs(context).getBoolean(KEY_PAIR_ENABLED, true);
    }

    static void setPairEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_PAIR_ENABLED, enabled).apply();
        if (enabled) {
            // 重新开启配对时换新码+新令牌，之前免配对的设备不自动放行
            refreshPairCode(context);
        }
    }

    /** 当前配对码，没有则生成一个。 */
    static String pairCode(Context context) {
        String code = prefs(context).getString(KEY_PAIR_CODE, null);
        if (code == null || code.length() != 4) {
            code = refreshPairCode(context);
        }
        return code;
    }

    /** 刷新配对码并轮换令牌（已配对手机需重新输入），返回新码。 */
    static String refreshPairCode(Context context) {
        SecureRandom random = new SecureRandom();
        String code = String.format(Locale.US, "%04d", random.nextInt(10000));
        prefs(context).edit()
                .putString(KEY_PAIR_CODE, code)
                .putString(KEY_TOKEN, newToken(random))
                .apply();
        return code;
    }

    private static String token(Context context) {
        String token = prefs(context).getString(KEY_TOKEN, null);
        if (token == null || token.length() < 16) {
            token = newToken(new SecureRandom());
            prefs(context).edit().putString(KEY_TOKEN, token).apply();
        }
        return token;
    }

    private static String newToken(SecureRandom random) {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 按开关状态启停服务；桌面启动/回到前台时调用（顺带处理 IP 变化）。 */
    static void sync(Context context) {
        try {
            if (isEnabled(context)) {
                context.startService(new Intent(context, RemoteService.class));
            } else {
                context.stopService(new Intent(context, RemoteService.class));
            }
        } catch (Exception ignored) {
            // 后台启动限制等情况下静默，下次桌面到前台再同步
        }
    }

    static String remoteUrl(Context context) {
        String ip = MainActivity.localIpv4();
        return ip != null ? "http://" + ip + ":" + PORT : null;
    }

    /** 桌面 Studio 地址（与遥控同一服务、同一配对码）。 */
    static String studioUrl(Context context) {
        String url = remoteUrl(context);
        return url != null ? url + "/studio" : null;
    }

    // ------------------------------------------------------------ 生命周期

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!isEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String desired = desiredBindAddress();
        if (running && desired.equals(boundAddress)) {
            return START_STICKY;
        }
        stopServer();
        startServer(desired);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopServer();
        super.onDestroy();
    }

    /** 只绑局域网 IPv4；拿不到局域网 IP 时只绑回环，绝不绑公网。 */
    private String desiredBindAddress() {
        String ip = MainActivity.localIpv4();
        if (ip != null && isPrivateIpv4(ip)) return ip;
        return "127.0.0.1";
    }

    private static boolean isPrivateIpv4(String ip) {
        try {
            InetAddress addr = InetAddress.getByName(ip);
            return addr.isSiteLocalAddress() || addr.isLoopbackAddress()
                    || addr.isLinkLocalAddress();
        } catch (Exception e) {
            return false;
        }
    }

    private void startServer(final String bindAddress) {
        running = true;
        boundAddress = bindAddress;
        serverThread = new Thread(new Runnable() {
            @Override
            public void run() {
                ServerSocket socket = null;
                try {
                    socket = new ServerSocket(PORT, 16,
                            InetAddress.getByName(bindAddress));
                    serverSocket = socket;
                    while (running) {
                        final Socket client = socket.accept();
                        InetAddress remote = client.getInetAddress();
                        if (remote == null || !(remote.isSiteLocalAddress()
                                || remote.isLoopbackAddress()
                                || remote.isLinkLocalAddress())) {
                            // 非局域网来源直接断开
                            closeQuietly(client);
                            continue;
                        }
                        if (!connectionSlots.tryAcquire()) {
                            closeQuietly(client);
                            continue;
                        }
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    handle(client);
                                } catch (Exception ignored) {
                                } finally {
                                    connectionSlots.release();
                                    closeQuietly(client);
                                }
                            }
                        }).start();
                    }
                } catch (IOException e) {
                    // 端口被占/绑定失败：安静退出，下次桌面到前台 sync 时重试
                    if (running) {
                        running = false;
                        boundAddress = null;
                    }
                } finally {
                    closeQuietly(socket);
                }
            }
        }, "tvhome-remote");
        serverThread.setDaemon(true);
        serverThread.start();
    }

    private void stopServer() {
        running = false;
        boundAddress = null;
        ServerSocket socket = serverSocket;
        serverSocket = null;
        closeQuietly(socket);
        serverThread = null;
    }

    private static void closeQuietly(ServerSocket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void closeQuietly(Socket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    // ------------------------------------------------------------ HTTP 处理

    private void handle(Socket client) throws IOException {
        client.setSoTimeout(5000);
        InputStream in = new BufferedInputStream(client.getInputStream());
        OutputStream out = client.getOutputStream();

        String headerText = readHeaders(in);
        if (headerText == null) return;
        String[] lines = headerText.split("\r\n");
        if (lines.length == 0) return;
        String[] requestLine = lines[0].split(" ");
        if (requestLine.length < 2) return;
        String method = requestLine[0];
        String rawPath = requestLine[1];

        Map<String, String> headers = new HashMap<String, String>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0) {
                headers.put(lines[i].substring(0, colon).trim()
                                .toLowerCase(Locale.US),
                        lines[i].substring(colon + 1).trim());
            }
        }

        int contentLength = 0;
        try {
            contentLength = Integer.parseInt(
                    headers.containsKey("content-length")
                            ? headers.get("content-length") : "0");
        } catch (Exception ignored) {
        }
        if (contentLength < 0 || contentLength > MAX_BODY_BYTES) {
            respond(out, 413, "text/plain; charset=utf-8",
                    "请求过大", null);
            return;
        }
        byte[] bodyBytes = readExactly(in, contentLength);
        String body = new String(bodyBytes, "UTF-8");

        String path = rawPath;
        String query = "";
        int q = rawPath.indexOf('?');
        if (q >= 0) {
            path = rawPath.substring(0, q);
            query = rawPath.substring(q + 1);
        }
        Map<String, String> params = parseForm(query);
        params.putAll(parseForm(body));
        String clientIp = client.getInetAddress() != null
                ? client.getInetAddress().getHostAddress() : "?";

        route(out, method, path, params, headers, clientIp);
    }

    private String readHeaders(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int matched = 0; // 已匹配的 \r\n\r\n 长度
        int b;
        while ((b = in.read()) != -1) {
            buffer.write(b);
            if (buffer.size() > MAX_HEADER_BYTES) return null;
            if ((matched == 0 || matched == 2) && b == '\r') {
                matched++;
            } else if ((matched == 1 || matched == 3) && b == '\n') {
                matched++;
                if (matched == 4) break;
            } else {
                matched = b == '\r' ? 1 : 0;
            }
        }
        if (buffer.size() == 0) return null;
        return new String(buffer.toByteArray(), "UTF-8");
    }

    private byte[] readExactly(InputStream in, int length) throws IOException {
        byte[] data = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = in.read(data, offset, length - offset);
            if (read < 0) break;
            offset += read;
        }
        return data;
    }

    private Map<String, String> parseForm(String form) {
        Map<String, String> params = new HashMap<String, String>();
        if (form == null || form.length() == 0) return params;
        for (String pair : form.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            try {
                params.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                        URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        return params;
    }

    private void respond(OutputStream out, int status, String contentType,
                         String body, Map<String, String> extraHeaders)
            throws IOException {
        byte[] bytes = body.getBytes("UTF-8");
        StringBuilder head = new StringBuilder();
        head.append("HTTP/1.1 ").append(status).append(' ')
                .append(statusText(status)).append("\r\n");
        head.append("Content-Type: ").append(contentType).append("\r\n");
        head.append("Content-Length: ").append(bytes.length).append("\r\n");
        head.append("Cache-Control: no-store\r\n");
        head.append("X-Content-Type-Options: nosniff\r\n");
        head.append("Connection: close\r\n");
        if (extraHeaders != null) {
            for (Map.Entry<String, String> e : extraHeaders.entrySet()) {
                head.append(e.getKey()).append(": ")
                        .append(e.getValue()).append("\r\n");
            }
        }
        head.append("\r\n");
        out.write(head.toString().getBytes("UTF-8"));
        out.write(bytes);
        out.flush();
    }

    private String statusText(int status) {
        switch (status) {
            case 200: return "OK";
            case 303: return "See Other";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 413: return "Payload Too Large";
            case 429: return "Too Many Requests";
            default: return "Error";
        }
    }

    // ------------------------------------------------------------ 路由

    private void route(OutputStream out, String method, String path,
                       Map<String, String> params,
                       Map<String, String> headers, String clientIp)
            throws IOException {
        if ("/pair".equals(path) && "POST".equals(method)) {
            handlePair(out, params, clientIp);
            return;
        }
        if (!isAuthorized(headers)) {
            if ("/".equals(path) || "/studio".equals(path)) {
                // 未配对跳配对页，配对成功后回跳原目标（遥控或 Studio）
                respond(out, 200, "text/html; charset=utf-8",
                        pairPage(null, path), null);
            } else {
                respond(out, 401, "application/json; charset=utf-8",
                        jsonResult(false, "未配对，请刷新页面输入配对码"), null);
            }
            return;
        }
        if ("/".equals(path) && "GET".equals(method)) {
            respond(out, 200, "text/html; charset=utf-8", remotePage(), null);
        } else if ("/studio".equals(path) && "GET".equals(method)) {
            respond(out, 200, "text/html; charset=utf-8",
                    Studio.page(), null);
        } else if ("/api/studio/state".equals(path)
                && "GET".equals(method)) {
            respond(out, 200, "application/json; charset=utf-8",
                    Studio.stateJson(this), null);
        } else if ("/api/studio".equals(path) && "POST".equals(method)) {
            if (!sameOrigin(headers)) {
                respond(out, 403, "application/json; charset=utf-8",
                        jsonResult(false, "来源校验失败"), null);
                return;
            }
            respond(out, 200, "application/json; charset=utf-8",
                    Studio.handleAction(this, params), null);
        } else if ("/api/apps".equals(path)) {
            respond(out, 200, "application/json; charset=utf-8",
                    appsJson(), null);
        } else if ("/api/status".equals(path)) {
            respond(out, 200, "application/json; charset=utf-8",
                    statusJson(), null);
        } else if ("/api/key".equals(path) && "POST".equals(method)) {
            respond(out, 200, "application/json; charset=utf-8",
                    handleKey(params.get("k")), null);
        } else if ("/api/launch".equals(path) && "POST".equals(method)) {
            respond(out, 200, "application/json; charset=utf-8",
                    handleLaunch(params.get("pkg")), null);
        } else if ("/api/text".equals(path) && "POST".equals(method)) {
            respond(out, 200, "application/json; charset=utf-8",
                    handleText(params.get("text")), null);
        } else {
            respond(out, 404, "text/plain; charset=utf-8", "Not Found", null);
        }
    }

    private boolean isAuthorized(Map<String, String> headers) {
        if (!isPairEnabled(this)) return true;
        String cookie = headers.get("cookie");
        if (cookie == null) return false;
        String expected = token(this);
        for (String part : cookie.split(";")) {
            String trimmed = part.trim();
            if (trimmed.startsWith(COOKIE_NAME + "=")) {
                return constantTimeEquals(
                        trimmed.substring(COOKIE_NAME.length() + 1), expected);
            }
        }
        return false;
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        int diff = 0;
        for (int i = 0; i < a.length(); i++) diff |= a.charAt(i) ^ b.charAt(i);
        return diff == 0;
    }

    /**
     * Studio 写接口的跨站防护：浏览器 POST 必带 Origin，要求其
     * host 与 Host 头一致（配合 SameSite=Strict Cookie 双保险）。
     * 无 Origin 的非浏览器客户端已通过配对 Cookie，不在此拦截。
     */
    private boolean sameOrigin(Map<String, String> headers) {
        String origin = headers.get("origin");
        if (origin == null || origin.length() == 0) return true;
        String host = headers.get("host");
        if (host == null) return false;
        int scheme = origin.indexOf("://");
        String originHost = scheme >= 0
                ? origin.substring(scheme + 3) : origin;
        int slash = originHost.indexOf('/');
        if (slash >= 0) originHost = originHost.substring(0, slash);
        return originHost.equalsIgnoreCase(host.trim());
    }

    /** 配对成功后的回跳目标白名单，只允许遥控页与 Studio。 */
    private static String safeNext(String next) {
        return "/studio".equals(next) ? "/studio" : "/";
    }

    private void handlePair(OutputStream out, Map<String, String> params,
                            String clientIp) throws IOException {
        String next = safeNext(params.get("next"));
        if (!isPairEnabled(this)) {
            redirect(out, next, null);
            return;
        }
        long now = System.currentTimeMillis();
        synchronized (pairFails) {
            long[] state = pairFails.get(clientIp);
            if (state != null && state[1] > now) {
                long seconds = (state[1] - now + 999) / 1000;
                respond(out, 429, "text/html; charset=utf-8",
                        pairPage("尝试太多次，请 " + seconds + " 秒后再试",
                                next), null);
                return;
            }
        }
        String code = params.get("code");
        if (code != null && constantTimeEquals(code.trim(), pairCode(this))) {
            synchronized (pairFails) {
                pairFails.remove(clientIp);
            }
            String cookie = COOKIE_NAME + "=" + token(this)
                    + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=2592000";
            redirect(out, next, cookie);
            return;
        }
        // 错误限速：计数 + 延迟响应，错满 5 次锁定 60 秒
        synchronized (pairFails) {
            long[] state = pairFails.get(clientIp);
            if (state == null) {
                state = new long[]{0, 0};
                pairFails.put(clientIp, state);
            }
            state[0]++;
            if (state[0] >= PAIR_MAX_FAILS) {
                state[0] = 0;
                state[1] = now + PAIR_LOCK_MS;
            }
        }
        try {
            Thread.sleep(400);
        } catch (InterruptedException ignored) {
        }
        respond(out, 401, "text/html; charset=utf-8",
                pairPage("配对码不对，看电视设置里的 4 位数字", next), null);
    }

    private void redirect(OutputStream out, String location, String cookie)
            throws IOException {
        Map<String, String> extra = new HashMap<String, String>();
        extra.put("Location", location);
        if (cookie != null) extra.put("Set-Cookie", cookie);
        respond(out, 303, "text/html; charset=utf-8", "", extra);
    }

    // ------------------------------------------------------------ 遥控动作

    private String handleKey(String key) {
        if (key == null) return jsonResult(false, "缺少按键");
        if ("volup".equals(key)) return adjustVolume(1);
        if ("voldown".equals(key)) return adjustVolume(-1);
        if ("mute".equals(key)) return toggleMute();
        if ("home".equals(key)) {
            try {
                Intent intent = new Intent(this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(intent);
                return jsonResult(true, "");
            } catch (Exception e) {
                return jsonResult(false, "拉起桌面失败");
            }
        }
        int keyCode;
        if ("up".equals(key)) keyCode = KeyEvent.KEYCODE_DPAD_UP;
        else if ("down".equals(key)) keyCode = KeyEvent.KEYCODE_DPAD_DOWN;
        else if ("left".equals(key)) keyCode = KeyEvent.KEYCODE_DPAD_LEFT;
        else if ("right".equals(key)) keyCode = KeyEvent.KEYCODE_DPAD_RIGHT;
        else if ("ok".equals(key)) keyCode = KeyEvent.KEYCODE_DPAD_CENTER;
        else if ("back".equals(key)) keyCode = KeyEvent.KEYCODE_BACK;
        else if ("menu".equals(key)) keyCode = KeyEvent.KEYCODE_MENU;
        else return jsonResult(false, "未知按键");

        // 1) 桌面在前台：直接分发给桌面（含其对话框），最可靠
        if (MainActivity.dispatchRemoteKey(keyCode)) {
            return jsonResult(true, "");
        }
        // 2) 其他应用前台：走可选的无障碍注入
        RemoteKeysService keys = RemoteKeysService.instance;
        if (keys != null && keys.injectKey(keyCode)) {
            return jsonResult(true, "");
        }
        // 3) 最后尝试 input 命令（普通权限大概率被系统拒绝）
        if (tryInputKeyEvent(keyCode)) {
            return jsonResult(true, "");
        }
        if (keys != null) {
            return jsonResult(false,
                    "无障碍注入没找到可操作焦点（菜单键在其他应用里不支持）");
        }
        if (RemoteKeysService.isEnabledInSettings(this)) {
            return jsonResult(false,
                    "无障碍服务已开启但未连上，重启电视或重开一次开关试试");
        }
        return jsonResult(false,
                "其他应用前台时按键被系统拒绝：请在电视「设置 → 无障碍」"
                        + "开启「电视桌面遥控注入」，或先按主页回桌面");
    }

    /** 普通权限执行 input keyevent 多半被拒；带超时，失败不阻塞。 */
    private boolean tryInputKeyEvent(final int keyCode) {
        try {
            final Process process = Runtime.getRuntime().exec(
                    new String[]{"input", "keyevent", String.valueOf(keyCode)});
            Thread waiter = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        process.waitFor();
                    } catch (Exception ignored) {
                    }
                }
            });
            waiter.start();
            waiter.join(800);
            if (waiter.isAlive()) {
                process.destroy();
                return false;
            }
            return process.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private String adjustVolume(int direction) {
        try {
            AudioManager audio = (AudioManager)
                    getSystemService(Context.AUDIO_SERVICE);
            if (audio == null) return jsonResult(false, "音量服务不可用");
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    direction > 0 ? AudioManager.ADJUST_RAISE
                            : AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI);
            return jsonResult(true, "音量 " + audio.getStreamVolume(
                    AudioManager.STREAM_MUSIC) + "/"
                    + audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        } catch (Exception e) {
            return jsonResult(false, "调音量失败");
        }
    }

    private String toggleMute() {
        try {
            AudioManager audio = (AudioManager)
                    getSystemService(Context.AUDIO_SERVICE);
            if (audio == null) return jsonResult(false, "音量服务不可用");
            if (Build.VERSION.SDK_INT >= 23) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_TOGGLE_MUTE,
                        AudioManager.FLAG_SHOW_UI);
            } else {
                boolean muted = audio.getStreamVolume(
                        AudioManager.STREAM_MUSIC) == 0;
                audio.setStreamMute(AudioManager.STREAM_MUSIC, !muted);
            }
            return jsonResult(true, "");
        } catch (Exception e) {
            return jsonResult(false, "静音切换失败");
        }
    }

    private String handleLaunch(String pkg) {
        if (pkg == null || !pkg.matches("[A-Za-z0-9_.]+")) {
            return jsonResult(false, "包名不对");
        }
        PackageManager pm = getPackageManager();
        Intent intent = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (intent == null) intent = pm.getLaunchIntentForPackage(pkg);
        if (intent == null) {
            return jsonResult(false, "这个应用没有可启动入口");
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
            MainActivity activity = MainActivity.instance();
            if (activity != null) activity.recordLaunch(pkg);
            String label = pkg;
            try {
                ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                CharSequence name = pm.getApplicationLabel(info);
                if (name != null) label = name.toString();
            } catch (Exception ignored) {
            }
            return jsonResult(true, "已打开 " + label);
        } catch (Exception e) {
            return jsonResult(false, "打开失败");
        }
    }

    private String handleText(String text) {
        if (text == null || text.trim().length() == 0) {
            return jsonResult(false, "先输入文字");
        }
        if (text.length() > MAX_TEXT_CHARS) {
            text = text.substring(0, MAX_TEXT_CHARS);
        }
        // 优先无障碍注入当前输入框
        RemoteKeysService keys = RemoteKeysService.instance;
        if (keys != null && keys.injectText(text)) {
            return jsonResult(true, "已输入到电视当前输入框");
        }
        // 否则复制到剪贴板 + Toast 提示在电视上粘贴
        final String clipText = text;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    ClipboardManager clipboard = (ClipboardManager)
                            getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(
                                ClipData.newPlainText("tvhome-remote", clipText));
                    }
                    String preview = clipText.length() > 30
                            ? clipText.substring(0, 30) + "…" : clipText;
                    Toast.makeText(RemoteService.this,
                            "手机传字已复制到剪贴板，长按输入框粘贴：" + preview,
                            Toast.LENGTH_LONG).show();
                } catch (Exception ignored) {
                }
            }
        });
        return jsonResult(true,
                "已复制到电视剪贴板，在电视输入框长按粘贴"
                        + "（开启无障碍注入可直接输入）");
    }

    private String statusJson() {
        int volume = -1;
        int maxVolume = -1;
        try {
            AudioManager audio = (AudioManager)
                    getSystemService(Context.AUDIO_SERVICE);
            if (audio != null) {
                volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            }
        } catch (Exception ignored) {
        }
        return "{\"ok\":true"
                + ",\"accessibility\":" + (RemoteKeysService.instance != null)
                + ",\"desktopForeground\":" + MainActivity.remoteForeground()
                + ",\"volume\":" + volume
                + ",\"maxVolume\":" + maxVolume + "}";
    }

    private String appsJson() {
        List<String[]> apps = launchableApps();
        StringBuilder sb = new StringBuilder("{\"ok\":true,\"apps\":[");
        for (int i = 0; i < apps.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"label\":").append(jsonString(apps.get(i)[0]))
                    .append(",\"pkg\":").append(jsonString(apps.get(i)[1]))
                    .append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    /** 与桌面相同的应用集合：LEANBACK_LAUNCHER + LAUNCHER 合并去重。 */
    synchronized List<String[]> launchableApps() {
        long now = System.currentTimeMillis();
        if (cachedApps != null && now - cachedAppsAt < 30000) {
            return cachedApps;
        }
        PackageManager pm = getPackageManager();
        Map<String, String> byPkg = new HashMap<String, String>();
        String[] categories = {Intent.CATEGORY_LEANBACK_LAUNCHER,
                Intent.CATEGORY_LAUNCHER};
        for (String category : categories) {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(category);
            List<ResolveInfo> infos = pm.queryIntentActivities(intent, 0);
            for (ResolveInfo info : infos) {
                String pkg = info.activityInfo.packageName;
                if (pkg.equals(getPackageName()) || byPkg.containsKey(pkg)) {
                    continue;
                }
                CharSequence label = info.loadLabel(pm);
                byPkg.put(pkg, label != null ? label.toString() : pkg);
            }
        }
        List<String[]> list = new ArrayList<String[]>();
        for (Map.Entry<String, String> e : byPkg.entrySet()) {
            list.add(new String[]{e.getValue(), e.getKey()});
        }
        final Collator collator = Collator.getInstance(Locale.CHINA);
        Collections.sort(list, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                return collator.compare(a[0], b[0]);
            }
        });
        cachedApps = list;
        cachedAppsAt = now;
        return list;
    }

    private String jsonResult(boolean ok, String message) {
        return "{\"ok\":" + ok + ",\"msg\":" + jsonString(message) + "}";
    }

    static String jsonString(String value) {
        if (value == null) return "\"\"";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append('"').toString();
    }

    // ------------------------------------------------------------ 手机页面

    private String pairPage(String error, String next) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=\"zh-CN\"><head>")
                .append("<meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,")
                .append("initial-scale=1,maximum-scale=1,user-scalable=no\">")
                .append("<title>")
                .append("/studio".equals(next) ? "桌面 Studio 配对" : "电视遥控配对")
                .append("</title><style>")
                .append(pageCss())
                .append("</style></head><body><div class=\"wrap\">")
                .append("<h1>")
                .append("/studio".equals(next) ? "桌面 Studio" : "电视遥控")
                .append("</h1>")
                .append("<p class=\"sub\">输入电视设置里显示的 4 位配对码</p>");
        if (error != null) {
            sb.append("<p class=\"err\">").append(escapeHtml(error))
                    .append("</p>");
        }
        sb.append("<form method=\"post\" action=\"/pair\">")
                .append("<input type=\"hidden\" name=\"next\" value=\"")
                .append(next).append("\">")
                .append("<input class=\"code\" name=\"code\" inputmode=\"numeric\"")
                .append(" pattern=\"[0-9]*\" maxlength=\"4\" autocomplete=\"off\"")
                .append(" placeholder=\"0000\" autofocus>")
                .append("<button class=\"primary\" type=\"submit\">配对</button>")
                .append("</form>")
                .append("<p class=\"hint\">配对码在电视桌面按菜单键 →「手机遥控」里看，")
                .append("配对成功后这台手机以后免输。</p>")
                .append("</div></body></html>");
        return sb.toString();
    }

    private String remotePage() {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=\"zh-CN\"><head>")
                .append("<meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,")
                .append("initial-scale=1,maximum-scale=1,user-scalable=no\">")
                .append("<title>电视遥控</title><style>")
                .append(pageCss())
                .append("</style></head><body><div class=\"wrap\">")
                .append("<h1>电视遥控 <span id=\"dot\" class=\"dot\"></span></h1>")
                .append("<p id=\"hint\" class=\"hint\"></p>")
                .append("<p class=\"hint\"><a href=\"/studio\" ")
                .append("style=\"color:#64d2ff;text-decoration:none\">")
                .append("桌面 Studio：可视化编辑 Dock / 壁纸 / 小组件 →</a></p>")
                // 方向键区
                .append("<div class=\"pad\">")
                .append("<span></span><button data-k=\"up\">▲</button><span></span>")
                .append("<button data-k=\"left\">◀</button>")
                .append("<button data-k=\"ok\" class=\"ok\">OK</button>")
                .append("<button data-k=\"right\">▶</button>")
                .append("<button data-k=\"back\">返回</button>")
                .append("<button data-k=\"down\">▼</button>")
                .append("<button data-k=\"menu\">菜单</button>")
                .append("</div>")
                .append("<div class=\"row\">")
                .append("<button data-k=\"home\">主页</button>")
                .append("<button data-k=\"voldown\">音量−</button>")
                .append("<button data-k=\"mute\">静音</button>")
                .append("<button data-k=\"volup\">音量+</button>")
                .append("</div>")
                // 传字
                .append("<h2>传字到电视</h2>")
                .append("<div class=\"row\">")
                .append("<input id=\"text\" type=\"text\" placeholder=\"输入文字…\">")
                .append("<button id=\"send\" class=\"primary shrink\">发送</button>")
                .append("</div>")
                // 应用列表
                .append("<h2>应用</h2>")
                .append("<input id=\"filter\" type=\"search\" placeholder=\"搜索应用\">")
                .append("<div id=\"apps\" class=\"apps\"></div>")
                .append("<p class=\"hint\">仅局域网可用。其他应用前台时方向键需要")
                .append("电视开启「电视桌面遥控注入」无障碍服务；音量、主页、")
                .append("应用启动不受影响。</p>")
                .append("</div><div id=\"toast\"></div>")
                .append("<script>")
                .append(pageJs())
                .append("</script></body></html>");
        return sb.toString();
    }

    static String pageCss() {
        return "*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}"
                + "body{margin:0;background:#0b1026;color:#fff;"
                + "font-family:-apple-system,'PingFang SC','Microsoft YaHei',sans-serif}"
                + ".wrap{max-width:480px;margin:0 auto;padding:20px 16px 40px}"
                + "h1{font-size:26px;margin:8px 0 4px}"
                + "h2{font-size:17px;margin:26px 0 10px;color:#cfd6ff}"
                + ".sub{color:#aab3d6;margin:0 0 20px}"
                + ".hint{color:#8b93b8;font-size:13px;line-height:1.6}"
                + ".err{color:#ff8a8a}"
                + ".dot{display:inline-block;width:10px;height:10px;"
                + "border-radius:50%;background:#30d158;vertical-align:middle}"
                + "button{background:#1c2450;color:#fff;border:1px solid #39427c;"
                + "border-radius:16px;font-size:17px;padding:16px 8px;"
                + "touch-action:manipulation;cursor:pointer}"
                + "button:active{background:#2c3878;transform:scale(.96)}"
                + ".pad{display:grid;grid-template-columns:1fr 1.2fr 1fr;"
                + "gap:10px;margin:14px 0}"
                + ".pad button{padding:22px 8px;font-size:20px}"
                + ".pad .ok{background:#0a84ff;border-color:#0a84ff;font-weight:700}"
                + ".row{display:flex;gap:10px}"
                + ".row button{flex:1}"
                + ".row .shrink{flex:0 0 88px}"
                + "input{width:100%;background:#141b3d;color:#fff;"
                + "border:1px solid #39427c;border-radius:14px;font-size:16px;"
                + "padding:14px}"
                + ".code{font-size:38px;text-align:center;letter-spacing:14px;"
                + "margin-bottom:14px}"
                + ".primary{background:#0a84ff;border-color:#0a84ff;width:100%}"
                + ".row .primary{width:auto}"
                + ".apps{display:grid;grid-template-columns:repeat(4,1fr);"
                + "gap:14px 8px;margin-top:14px}"
                + ".app{background:none;border:none;padding:4px 2px;"
                + "display:flex;flex-direction:column;align-items:center;gap:6px}"
                + ".app .icon{width:54px;height:54px;border-radius:15px;"
                + "display:flex;align-items:center;justify-content:center;"
                + "font-size:24px;font-weight:700;color:#fff}"
                + ".app .name{font-size:12px;color:#dbe1ff;max-width:76px;"
                + "overflow:hidden;text-overflow:ellipsis;white-space:nowrap}"
                + "#toast{position:fixed;left:50%;bottom:28px;"
                + "transform:translateX(-50%);background:rgba(20,26,58,.95);"
                + "border:1px solid #39427c;color:#fff;padding:10px 18px;"
                + "border-radius:999px;font-size:14px;opacity:0;"
                + "transition:opacity .25s;pointer-events:none;max-width:90vw;"
                + "text-align:center}"
                + "#toast.show{opacity:1}";
    }

    private String pageJs() {
        return "var toastTimer=null;"
                + "function toast(msg){if(!msg)return;var t=document.getElementById('toast');"
                + "t.textContent=msg;t.className='show';clearTimeout(toastTimer);"
                + "toastTimer=setTimeout(function(){t.className=''},2600)}"
                + "function post(path,params){var body=new URLSearchParams(params);"
                + "return fetch(path,{method:'POST',body:body})"
                + ".then(function(r){return r.json()})"
                + ".then(function(j){if(j.msg)toast(j.msg);return j})"
                + ".catch(function(){toast('连不上电视，检查同一 Wi-Fi')})}"
                + "document.querySelectorAll('[data-k]').forEach(function(b){"
                + "b.addEventListener('click',function(){"
                + "if(navigator.vibrate)navigator.vibrate(10);"
                + "post('/api/key',{k:b.getAttribute('data-k')})})});"
                + "document.getElementById('send').addEventListener('click',function(){"
                + "var input=document.getElementById('text');"
                + "if(!input.value.trim()){toast('先输入文字');return}"
                + "post('/api/text',{text:input.value}).then(function(j){"
                + "if(j&&j.ok)input.value=''})});"
                + "var allApps=[];"
                + "function colorOf(s){var h=0;for(var i=0;i<s.length;i++)"
                + "h=(h*31+s.charCodeAt(i))%360;return 'hsl('+h+',65%,45%)'}"
                + "function renderApps(filter){var box=document.getElementById('apps');"
                + "box.innerHTML='';allApps.forEach(function(app){"
                + "if(filter&&app.label.indexOf(filter)<0)return;"
                + "var b=document.createElement('button');b.className='app';"
                + "var icon=document.createElement('span');icon.className='icon';"
                + "icon.style.background=colorOf(app.pkg);"
                + "icon.textContent=app.label.charAt(0)||'?';"
                + "var name=document.createElement('span');name.className='name';"
                + "name.textContent=app.label;b.appendChild(icon);b.appendChild(name);"
                + "b.addEventListener('click',function(){"
                + "post('/api/launch',{pkg:app.pkg})});box.appendChild(b)})}"
                + "fetch('/api/apps').then(function(r){return r.json()})"
                + ".then(function(j){allApps=j.apps||[];renderApps('')})"
                + ".catch(function(){toast('应用列表加载失败')});"
                + "document.getElementById('filter').addEventListener('input',"
                + "function(e){renderApps(e.target.value.trim())});"
                + "function poll(){fetch('/api/status')"
                + ".then(function(r){return r.json()}).then(function(j){"
                + "document.getElementById('dot').style.background='#30d158';"
                + "var hint=document.getElementById('hint');"
                + "if(j.desktopForeground)hint.textContent='桌面在前台，方向键直接可用';"
                + "else if(j.accessibility)hint.textContent='其他应用前台，无障碍注入已开启';"
                + "else hint.textContent='其他应用前台：方向键需在电视开启无障碍注入，'"
                + "+'音量/主页/启动应用不受影响';})"
                + ".catch(function(){document.getElementById('dot')"
                + ".style.background='#ff453a'})}"
                + "poll();setInterval(poll,5000);";
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
