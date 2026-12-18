package com.linshao.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 桌面 Studio（阶段三）：在手机遥控的同一个局域网 HTTP 服务上
 * 提供 /studio 可视化编辑页。手机/电脑浏览器打开
 * http://电视IP:9527/studio 即可编辑 Dock 固定与排序、壁纸、
 * 小组件、天气城市、档案、屏保与动态壁纸，保存即写入与桌面
 * 相同的 SharedPreferences 并通知 MainActivity 实时刷新。
 *
 * 安全边界与遥控页一致：路由层已校验配对 Cookie（未配对跳
 * 配对页，配对成功回跳 /studio）；本类对每个写操作再做参数
 * 白名单校验——包名必须是已安装的可启动应用、壁纸/城市/闲置
 * 时长必须是枚举值、档案 id 必须已存在、档案名剥离分隔符并
 * 限长。页面渲染全部用 textContent 填充服务端数据，不拼
 * innerHTML，避免应用名/档案名注入脚本。
 */
final class Studio {

    private Studio() {
    }

    private static final int MAX_DOCK_PINS = 6;
    private static final int[] IDLE_OPTIONS = {0, 1, 3, 5, 10};
    private static final int[] WALLPAPER_IDS = {
            0, 1, 2, 3, 4, 5,
            Wallpapers.PARTICLES, Wallpapers.BING, Wallpapers.SYSTEM_LIVE
    };

    // ------------------------------------------------------------ 状态读取

    static class ProfileInfo {
        String id;
        String name;
        int color;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(
                MainActivity.PREFS, Context.MODE_PRIVATE);
    }

    /** 与 MainActivity.profiles() 同格式；为空时按预设三档案播种。 */
    static List<ProfileInfo> profiles(Context context) {
        String saved = prefs(context).getString(MainActivity.KEY_PROFILES, "");
        List<ProfileInfo> list = new ArrayList<ProfileInfo>();
        if (saved != null && saved.length() > 0) {
            for (String part : saved.split(";")) {
                String[] f = part.split("\\|", -1);
                if (f.length >= 3 && f[0].length() > 0) {
                    ProfileInfo pr = new ProfileInfo();
                    pr.id = f[0];
                    pr.name = f[1];
                    try {
                        pr.color = Integer.parseInt(f[2]);
                    } catch (Exception e) {
                        pr.color = MainActivity.PROFILE_COLORS[0];
                    }
                    list.add(pr);
                }
            }
        }
        if (list.isEmpty()) {
            String[] names = {"默认", "家人", "儿童"};
            String[] ids = {"default", "family", "kids"};
            for (int i = 0; i < names.length; i++) {
                ProfileInfo pr = new ProfileInfo();
                pr.id = ids[i];
                pr.name = names[i];
                pr.color = MainActivity.PROFILE_COLORS[i];
                list.add(pr);
            }
            saveProfiles(context, list);
        }
        return list;
    }

    private static void saveProfiles(Context context, List<ProfileInfo> list) {
        StringBuilder sb = new StringBuilder();
        for (ProfileInfo pr : list) {
            if (sb.length() > 0) sb.append(';');
            sb.append(pr.id).append('|')
                    .append(pr.name.replace("|", "").replace(";", ""))
                    .append('|').append(pr.color);
        }
        prefs(context).edit()
                .putString(MainActivity.KEY_PROFILES, sb.toString()).apply();
    }

    private static ProfileInfo currentProfile(Context context) {
        String id = prefs(context).getString(
                MainActivity.KEY_CURRENT_PROFILE, "default");
        List<ProfileInfo> list = profiles(context);
        for (ProfileInfo pr : list) {
            if (pr.id.equals(id)) return pr;
        }
        return list.get(0);
    }

    /** 当前档案的 Dock 固定（原始顺序，含可能已卸载的包名）。 */
    private static List<String> dockPins(Context context, String profileId) {
        SharedPreferences p = prefs(context);
        String saved = p.getString(
                MainActivity.KEY_DOCK_PINS + "_" + profileId, null);
        if (saved == null && "default".equals(profileId)) {
            saved = p.getString(MainActivity.KEY_DOCK_PINS, "");
        }
        List<String> pins = new ArrayList<String>();
        if (saved != null && saved.length() > 0) {
            for (String pkg : saved.split(",")) {
                if (pkg.length() > 0 && !pins.contains(pkg)) pins.add(pkg);
            }
        }
        return pins;
    }

    private static void saveDockPins(Context context, String profileId,
                                     List<String> pins) {
        StringBuilder sb = new StringBuilder();
        for (String pkg : pins) {
            if (sb.length() > 0) sb.append(',');
            sb.append(pkg);
        }
        prefs(context).edit().putString(
                MainActivity.KEY_DOCK_PINS + "_" + profileId,
                sb.toString()).apply();
    }

    private static int wallpaperId(Context context, String profileId) {
        SharedPreferences p = prefs(context);
        String key = MainActivity.KEY_WALLPAPER + "_" + profileId;
        if (p.contains(key)) return p.getInt(key, 0);
        if ("default".equals(profileId)) {
            return p.getInt(MainActivity.KEY_WALLPAPER, 0);
        }
        return 0;
    }

    /** 完整状态 JSON，页面据此渲染；写操作后也返回最新状态。 */
    static String stateJson(RemoteService service) {
        Context context = service;
        SharedPreferences p = prefs(context);
        ProfileInfo current = currentProfile(context);
        List<ProfileInfo> profiles = profiles(context);
        List<String[]> apps = service.launchableApps();

        Set<String> installed = new HashSet<String>();
        for (String[] app : apps) installed.add(app[1]);

        // 已固定（只保留已安装的）+ 有效 Dock（固定在前、其余按序补齐 6）
        List<String> pins = new ArrayList<String>();
        for (String pkg : dockPins(context, current.id)) {
            if (installed.contains(pkg) && pins.size() < MAX_DOCK_PINS) {
                pins.add(pkg);
            }
        }
        List<String> dock = new ArrayList<String>(pins);
        for (String[] app : apps) {
            if (dock.size() >= MAX_DOCK_PINS) break;
            if (!dock.contains(app[1])) dock.add(app[1]);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("{\"ok\":true");
        sb.append(",\"profile\":").append(RemoteService.jsonString(current.id));
        sb.append(",\"profiles\":[");
        for (int i = 0; i < profiles.size(); i++) {
            ProfileInfo pr = profiles.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"id\":").append(RemoteService.jsonString(pr.id))
                    .append(",\"name\":")
                    .append(RemoteService.jsonString(pr.name))
                    .append(",\"color\":").append(RemoteService.jsonString(
                            String.format(Locale.US, "#%06X",
                                    pr.color & 0xFFFFFF)))
                    .append('}');
        }
        sb.append(']');
        sb.append(",\"pins\":").append(jsonStringArray(pins));
        sb.append(",\"dock\":").append(jsonStringArray(dock));
        sb.append(",\"apps\":[");
        for (int i = 0; i < apps.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"label\":")
                    .append(RemoteService.jsonString(apps.get(i)[0]))
                    .append(",\"pkg\":")
                    .append(RemoteService.jsonString(apps.get(i)[1]))
                    .append('}');
        }
        sb.append(']');
        sb.append(",\"wallpaper\":").append(wallpaperId(context, current.id));
        sb.append(",\"wallpapers\":[");
        for (int i = 0; i < WALLPAPER_IDS.length; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"id\":").append(WALLPAPER_IDS[i])
                    .append(",\"name\":").append(RemoteService.jsonString(
                            Wallpapers.nameOf(WALLPAPER_IDS[i])))
                    .append('}');
        }
        sb.append(']');
        sb.append(",\"widgets\":")
                .append(p.getInt(MainActivity.KEY_WIDGETS_MASK, 0xF) & 0xF);
        sb.append(",\"weatherCity\":")
                .append(p.getInt(MainActivity.KEY_WEATHER_CITY, 0));
        sb.append(",\"weatherCustom\":").append(RemoteService.jsonString(
                p.getString(MainActivity.KEY_WEATHER_CUSTOM, "")));
        sb.append(",\"cities\":[");
        for (int i = 0; i < MainActivity.CITY_NAMES.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(RemoteService.jsonString(MainActivity.CITY_NAMES[i]));
        }
        sb.append(']');
        sb.append(",\"idle\":").append(p.getInt(
                MainActivity.KEY_IDLE_MINUTES, MainActivity.DEFAULT_IDLE_MINUTES));
        sb.append(",\"dynamic\":")
                .append(p.getBoolean(MainActivity.KEY_DYNAMIC, true));
        sb.append('}');
        return sb.toString();
    }

    private static String jsonStringArray(List<String> values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(RemoteService.jsonString(values.get(i)));
        }
        return sb.append(']').toString();
    }

    // ------------------------------------------------------------ 写操作

    /**
     * 统一写入口：action 分发 + 参数白名单校验。成功写入后通知
     * 桌面实时刷新，并返回最新状态供页面重渲染。
     */
    static String handleAction(RemoteService service,
                               Map<String, String> params) {
        Context context = service;
        String action = params.get("action");
        if (action == null) return result(service, false, "缺少 action");
        try {
            if ("dock_set".equals(action)) {
                return dockSet(service, params.get("pins"));
            } else if ("dock_add".equals(action)) {
                return dockAddRemove(service, params.get("pkg"), true);
            } else if ("dock_remove".equals(action)) {
                return dockAddRemove(service, params.get("pkg"), false);
            } else if ("wallpaper".equals(action)) {
                return setWallpaper(service, params.get("id"));
            } else if ("widgets".equals(action)) {
                return setWidgets(service, params.get("mask"));
            } else if ("weather_city".equals(action)) {
                return setWeatherCity(service, params.get("idx"),
                        params.get("custom"));
            } else if ("profile_switch".equals(action)) {
                return switchProfile(service, params.get("id"));
            } else if ("profile_rename".equals(action)) {
                return renameProfile(service, params.get("id"),
                        params.get("name"));
            } else if ("idle".equals(action)) {
                return setIdle(service, params.get("minutes"));
            } else if ("dynamic".equals(action)) {
                return setDynamic(service, params.get("on"));
            }
            return result(service, false, "未知操作");
        } catch (Exception e) {
            return result(service, false, "保存失败，请重试");
        }
    }

    private static String result(RemoteService service, boolean ok,
                                 String msg) {
        if (ok) {
            // 保存即生效：通知桌面重载 Dock/壁纸/小组件/档案/屏保
            MainActivity.notifyStudioChanged();
        }
        // stateJson 以 {"ok":true 开头，这里替换成带 msg 的信封
        String state = stateJson(service);
        String envelope = "{\"ok\":" + ok + ",\"msg\":"
                + RemoteService.jsonString(msg) + ",\"state\":";
        return envelope + state + "}";
    }

    private static Set<String> installedPkgs(RemoteService service) {
        Set<String> set = new HashSet<String>();
        for (String[] app : service.launchableApps()) set.add(app[1]);
        return set;
    }

    private static boolean validPkg(RemoteService service, String pkg) {
        return pkg != null && pkg.matches("[A-Za-z0-9_.]+")
                && installedPkgs(service).contains(pkg);
    }

    /** 拖拽排序/上移下移后整表保存：顺序即 Dock 固定顺序。 */
    private static String dockSet(RemoteService service, String pinsParam) {
        List<String> pins = new ArrayList<String>();
        if (pinsParam != null && pinsParam.trim().length() > 0) {
            for (String pkg : pinsParam.split(",")) {
                pkg = pkg.trim();
                if (pkg.length() == 0) continue;
                if (!validPkg(service, pkg)) {
                    return result(service, false, "有应用不在已安装列表里");
                }
                if (pins.contains(pkg)) {
                    return result(service, false, "Dock 里有重复应用");
                }
                pins.add(pkg);
            }
        }
        if (pins.size() > MAX_DOCK_PINS) {
            return result(service, false, "Dock 最多固定 6 个");
        }
        saveDockPins(service, currentProfile(service).id, pins);
        return result(service, true, "Dock 已保存");
    }

    private static String dockAddRemove(RemoteService service, String pkg,
                                        boolean add) {
        if (!validPkg(service, pkg)) {
            return result(service, false, "这个应用不在已安装列表里");
        }
        String profileId = currentProfile(service).id;
        // 以已安装的固定为准编辑，顺带清掉已卸载应用的残留固定
        Set<String> installed = installedPkgs(service);
        List<String> pins = new ArrayList<String>();
        for (String pin : dockPins(service, profileId)) {
            if (installed.contains(pin)) pins.add(pin);
        }
        if (add) {
            if (pins.contains(pkg)) {
                return result(service, false, "已经固定在 Dock 里了");
            }
            if (pins.size() >= MAX_DOCK_PINS) {
                return result(service, false, "Dock 已固定满 6 个，先移除一个");
            }
            pins.add(pkg);
        } else {
            if (!pins.remove(pkg)) {
                return result(service, false, "它没有固定在 Dock 里");
            }
        }
        saveDockPins(service, profileId, pins);
        return result(service, true, add ? "已固定到 Dock" : "已从 Dock 移除");
    }

    private static String setWallpaper(RemoteService service, String idParam) {
        int id = parseInt(idParam, Integer.MIN_VALUE);
        boolean known = false;
        for (int candidate : WALLPAPER_IDS) {
            if (candidate == id) known = true;
        }
        if (!known) return result(service, false, "壁纸选项不对");
        prefs(service).edit().putInt(
                MainActivity.KEY_WALLPAPER + "_" + currentProfile(service).id,
                id).apply();
        return result(service, true, "壁纸：" + Wallpapers.nameOf(id));
    }

    private static String setWidgets(RemoteService service, String maskParam) {
        int mask = parseInt(maskParam, -1);
        if (mask < 0 || mask > 0xF) {
            return result(service, false, "小组件开关参数不对");
        }
        prefs(service).edit()
                .putInt(MainActivity.KEY_WIDGETS_MASK, mask).apply();
        return result(service, true, "小组件已保存");
    }

    private static String setWeatherCity(RemoteService service, String idxParam,
                                         String customParam) {
        int idx = parseInt(idxParam, Integer.MIN_VALUE);
        SharedPreferences.Editor editor = prefs(service).edit();
        if (idx >= 0 && idx < MainActivity.CITY_NAMES.length) {
            editor.putInt(MainActivity.KEY_WEATHER_CITY, idx);
        } else if (idx == -1) {
            String custom = customParam == null ? ""
                    : customParam.trim().replace("，", ",");
            String[] f = custom.split(",");
            boolean ok = false;
            if (f.length == 2) {
                try {
                    double lat = Double.parseDouble(f[0].trim());
                    double lon = Double.parseDouble(f[1].trim());
                    ok = lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180
                            && !Double.isNaN(lat) && !Double.isNaN(lon);
                    if (ok) {
                        custom = String.format(Locale.US, "%s,%s",
                                f[0].trim(), f[1].trim());
                    }
                } catch (Exception ignored) {
                }
            }
            if (!ok) {
                return result(service, false,
                        "自定义经纬度格式不对，应为 纬度,经度");
            }
            editor.putInt(MainActivity.KEY_WEATHER_CITY, -1)
                    .putString(MainActivity.KEY_WEATHER_CUSTOM, custom);
        } else {
            return result(service, false, "城市选项不对");
        }
        // 清天气缓存时间，桌面立即按新城市重拉
        editor.putLong(MainActivity.KEY_WEATHER_TIME, 0).apply();
        return result(service, true, "天气城市已保存");
    }

    private static String switchProfile(RemoteService service, String id) {
        for (ProfileInfo pr : profiles(service)) {
            if (pr.id.equals(id)) {
                prefs(service).edit().putString(
                        MainActivity.KEY_CURRENT_PROFILE, pr.id).apply();
                return result(service, true, "已切换档案：" + pr.name);
            }
        }
        return result(service, false, "档案不存在");
    }

    private static String renameProfile(RemoteService service, String id,
                                        String nameParam) {
        String name = nameParam == null ? "" : nameParam.trim()
                .replace("|", "").replace(";", "");
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c >= 0x20 && c != 0x7F) clean.append(c);
        }
        name = clean.toString().trim();
        if (name.length() == 0) {
            return result(service, false, "档案名不能为空");
        }
        if (name.length() > 20) name = name.substring(0, 20);
        List<ProfileInfo> list = profiles(service);
        for (ProfileInfo pr : list) {
            if (pr.id.equals(id)) {
                pr.name = name;
                saveProfiles(service, list);
                return result(service, true, "档案已改名：" + name);
            }
        }
        return result(service, false, "档案不存在");
    }

    private static String setIdle(RemoteService service, String minutesParam) {
        int minutes = parseInt(minutesParam, -1);
        boolean known = false;
        for (int option : IDLE_OPTIONS) {
            if (option == minutes) known = true;
        }
        if (!known) return result(service, false, "屏保时长选项不对");
        prefs(service).edit()
                .putInt(MainActivity.KEY_IDLE_MINUTES, minutes).apply();
        return result(service, true,
                minutes == 0 ? "屏保已关闭" : "闲置 " + minutes + " 分钟进屏保");
    }

    private static String setDynamic(RemoteService service, String onParam) {
        if (!"0".equals(onParam) && !"1".equals(onParam)) {
            return result(service, false, "动态壁纸开关参数不对");
        }
        boolean on = "1".equals(onParam);
        prefs(service).edit()
                .putBoolean(MainActivity.KEY_DYNAMIC, on).apply();
        return result(service, true, "动态壁纸" + (on ? "已开启" : "已关闭"));
    }

    private static int parseInt(String value, int fallback) {
        if (value == null) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    // ------------------------------------------------------------ 编辑页面

    /** Studio 页面：与遥控页同一套深色玻璃风，响应式。纯静态 HTML。 */
    static String page() {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=\"zh-CN\"><head>")
                .append("<meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,")
                .append("initial-scale=1\">")
                .append("<title>桌面 Studio</title><style>")
                .append(RemoteService.pageCss())
                .append(studioCss())
                .append("</style></head><body><div class=\"wrap studio\">")
                .append("<h1>桌面 Studio <span id=\"dot\" class=\"dot\"></span></h1>")
                .append("<p class=\"sub\">编辑电视桌面，保存即生效，电视实时刷新。")
                .append("<a class=\"toplink\" href=\"/\">去手机遥控 →</a></p>")

                .append("<section class=\"card\"><h2>档案</h2>")
                .append("<div id=\"profiles\" class=\"chips\"></div>")
                .append("<div class=\"row rename\">")
                .append("<input id=\"rename\" type=\"text\" maxlength=\"20\"")
                .append(" placeholder=\"当前档案新名字\">")
                .append("<button id=\"renameBtn\" class=\"primary shrink\">改名</button>")
                .append("</div>")
                .append("<p class=\"hint\">每个档案独立 Dock 固定与壁纸；")
                .append("小组件、天气、屏保为全局设置。新增/删除档案在电视设置里。</p>")
                .append("</section>")

                .append("<section class=\"card\"><h2>Dock 固定（拖拽排序）</h2>")
                .append("<div id=\"dock\" class=\"docklist\"></div>")
                .append("<div id=\"autofill\"></div>")
                .append("<p class=\"hint\">拖动 ⠿ 手柄排序（电脑鼠标拖拽、手机触摸拖动），")
                .append("或用 ↑ ↓ 按钮。最多固定 6 个；未固定满时电视按应用顺序")
                .append("自动补齐到 6 个（灰色行）。</p>")
                .append("</section>")

                .append("<section class=\"card\"><h2>全部应用</h2>")
                .append("<input id=\"filter\" type=\"search\" placeholder=\"搜索应用\">")
                .append("<div id=\"apps\" class=\"applist\"></div>")
                .append("</section>")

                .append("<section class=\"card\"><h2>壁纸（当前档案）</h2>")
                .append("<div id=\"wallpapers\" class=\"wallgrid\"></div>")
                .append("</section>")

                .append("<section class=\"card\"><h2>小组件</h2>")
                .append("<div id=\"widgets\"></div>")
                .append("<h3>天气城市</h3>")
                .append("<div class=\"row\">")
                .append("<select id=\"city\"></select>")
                .append("</div>")
                .append("<div class=\"row rename\" id=\"customRow\" hidden>")
                .append("<input id=\"custom\" type=\"text\"")
                .append(" placeholder=\"纬度,经度，如 31.23,121.47\">")
                .append("<button id=\"customBtn\" class=\"primary shrink\">保存</button>")
                .append("</div>")
                .append("</section>")

                .append("<section class=\"card\"><h2>屏保与动态壁纸</h2>")
                .append("<h3>航拍屏保闲置时长</h3>")
                .append("<div id=\"idle\" class=\"chips\"></div>")
                .append("<div id=\"dynamicRow\"></div>")
                .append("<p class=\"hint\">动态壁纸开启后，停留在桌面 10 秒")
                .append("航拍视频会在磁贴后播放，任意键停止。</p>")
                .append("</section>")

                .append("<p class=\"hint\">仅局域网可用，与遥控页同一配对码；")
                .append("不要在路由器上把 9527 端口转发到公网。</p>")
                .append("</div><div id=\"toast\"></div>")
                .append("<script>")
                .append(studioJs())
                .append("</script></body></html>");
        return sb.toString();
    }

    private static String studioCss() {
        return ".studio{max-width:860px}"
                + ".toplink{color:#64d2ff;text-decoration:none;margin-left:8px}"
                + ".card{background:rgba(28,36,80,.55);"
                + "border:1px solid rgba(120,140,255,.25);border-radius:20px;"
                + "padding:6px 18px 18px;margin:16px 0;"
                + "backdrop-filter:blur(14px);-webkit-backdrop-filter:blur(14px)}"
                + ".card h2{margin:16px 0 12px}"
                + "h3{font-size:15px;color:#cfd6ff;margin:18px 0 8px}"
                + ".chips{display:flex;flex-wrap:wrap;gap:10px}"
                + ".chip{padding:10px 18px;border-radius:999px;font-size:15px;"
                + "display:flex;align-items:center;gap:8px}"
                + ".chip .pdot{width:12px;height:12px;border-radius:50%}"
                + ".chip.on{background:#0a84ff;border-color:#0a84ff;font-weight:700}"
                + ".rename{margin-top:12px}"
                + ".docklist{position:relative;display:flex;"
                + "flex-direction:column;gap:8px}"
                + ".dockrow{display:flex;align-items:center;gap:12px;height:64px;"
                + "background:rgba(20,27,61,.85);border:1px solid #39427c;"
                + "border-radius:16px;padding:0 12px;user-select:none;"
                + "-webkit-user-select:none}"
                + ".dockrow.dragging{opacity:.55;border-color:#0a84ff}"
                + ".dockrow.auto{opacity:.55;border-style:dashed}"
                + ".handle{font-size:22px;color:#8b93b8;cursor:grab;"
                + "touch-action:none;padding:10px 4px}"
                + ".handle:active{cursor:grabbing}"
                + ".aicon{width:44px;height:44px;border-radius:12px;flex:0 0 44px;"
                + "display:flex;align-items:center;justify-content:center;"
                + "font-size:20px;font-weight:700;color:#fff}"
                + ".aname{flex:1;min-width:0}"
                + ".aname .n{font-size:16px;white-space:nowrap;overflow:hidden;"
                + "text-overflow:ellipsis}"
                + ".aname .p{font-size:12px;color:#8b93b8;white-space:nowrap;"
                + "overflow:hidden;text-overflow:ellipsis}"
                + ".mini{padding:8px 12px;font-size:15px;border-radius:12px}"
                + ".insertline{position:absolute;left:0;right:0;height:3px;"
                + "background:#0a84ff;border-radius:2px;pointer-events:none;"
                + "display:none;z-index:2}"
                + ".applist{margin-top:12px;display:flex;flex-direction:column;"
                + "gap:8px;max-height:420px;overflow:auto}"
                + ".approw{display:flex;align-items:center;gap:12px;"
                + "background:rgba(20,27,61,.6);border:1px solid #2c3878;"
                + "border-radius:16px;padding:8px 12px}"
                + ".approw .mini.on{background:#30d158;border-color:#30d158;"
                + "color:#06280f;font-weight:700}"
                + ".approw .mini:disabled{opacity:.4}"
                + ".wallgrid{display:grid;"
                + "grid-template-columns:repeat(auto-fill,minmax(150px,1fr));gap:12px}"
                + ".wall{border:2px solid transparent;border-radius:16px;"
                + "padding:0;overflow:hidden;text-align:left;background:#141b3d}"
                + ".wall .prev{height:84px}"
                + ".wall .wname{padding:10px 12px;font-size:14px}"
                + ".wall.on{border-color:#0a84ff}"
                + ".wall.on .wname{color:#64d2ff;font-weight:700}"
                + ".switchrow{display:flex;align-items:center;gap:12px;"
                + "padding:10px 0;border-bottom:1px solid rgba(120,140,255,.15)}"
                + ".switchrow:last-child{border-bottom:none}"
                + ".switchrow .lab{flex:1;font-size:16px}"
                + ".switch{width:56px;height:32px;border-radius:999px;padding:0;"
                + "position:relative;background:#39427c;border-color:#39427c;"
                + "flex:0 0 56px}"
                + ".switch::after{content:'';position:absolute;top:3px;left:3px;"
                + "width:24px;height:24px;border-radius:50%;background:#fff;"
                + "transition:left .2s}"
                + ".switch.on{background:#30d158;border-color:#30d158}"
                + ".switch.on::after{left:27px}"
                + "select{width:100%;background:#141b3d;color:#fff;"
                + "border:1px solid #39427c;border-radius:14px;font-size:16px;"
                + "padding:14px}"
                + "@media (max-width:560px){.wallgrid{"
                + "grid-template-columns:repeat(2,1fr)}"
                + ".aname .p{display:none}}";
    }

    private static String studioJs() {
        return "var S=null,toastTimer=null;"
                + "function toast(m){if(!m)return;var t=document.getElementById('toast');"
                + "t.textContent=m;t.className='show';clearTimeout(toastTimer);"
                + "toastTimer=setTimeout(function(){t.className=''},2600)}"
                + "function el(tag,cls,text){var e=document.createElement(tag);"
                + "if(cls)e.className=cls;if(text!=null)e.textContent=text;return e}"
                + "function colorOf(s){var h=0;for(var i=0;i<s.length;i++)"
                + "h=(h*31+s.charCodeAt(i))%360;return 'hsl('+h+',65%,45%)'}"
                + "function appOf(pkg){for(var i=0;i<S.apps.length;i++)"
                + "if(S.apps[i].pkg===pkg)return S.apps[i];return{label:pkg,pkg:pkg}}"
                + "function post(params){return fetch('/api/studio',"
                + "{method:'POST',body:new URLSearchParams(params)})"
                + ".then(function(r){return r.json()})"
                + ".then(function(j){if(j.state){S=j.state;render()}"
                + "if(j.msg)toast(j.msg);return j})"
                + ".catch(function(){toast('连不上电视，检查同一 Wi-Fi')})}"
                + "function load(){fetch('/api/studio/state')"
                + ".then(function(r){if(r.status===401){location.href='/studio';"
                + "throw 0}return r.json()})"
                + ".then(function(j){S=j;render();"
                + "document.getElementById('dot').style.background='#30d158'})"
                + ".catch(function(){document.getElementById('dot')"
                + ".style.background='#ff453a'})}"
                // ---------- 渲染 ----------
                + "function render(){if(!S)return;renderProfiles();renderDock();"
                + "renderApps();renderWalls();renderWidgets();renderIdle()}"
                + "function renderProfiles(){var box=document.getElementById('profiles');"
                + "box.innerHTML='';S.profiles.forEach(function(pr){"
                + "var b=el('button','chip'+(pr.id===S.profile?' on':''));"
                + "var d=el('span','pdot');d.style.background=pr.color;"
                + "b.appendChild(d);b.appendChild(el('span',null,pr.name));"
                + "b.addEventListener('click',function(){"
                + "if(pr.id!==S.profile)post({action:'profile_switch',id:pr.id})});"
                + "box.appendChild(b)});"
                + "var cur=S.profiles.filter(function(p){return p.id===S.profile})[0];"
                + "var input=document.getElementById('rename');"
                + "if(document.activeElement!==input)"
                + "input.value=cur?cur.name:''}"
                + "function dockRow(pkg,idx,pinned){var app=appOf(pkg);"
                + "var row=el('div','dockrow'+(pinned?'':' auto'));"
                + "row.setAttribute('data-pkg',pkg);"
                + "if(pinned){var h=el('span','handle','⠿');"
                + "h.title='拖动排序';row.appendChild(h);attachDrag(row,h)}"
                + "var icon=el('span','aicon',app.label.charAt(0)||'?');"
                + "icon.style.background=colorOf(pkg);row.appendChild(icon);"
                + "var name=el('div','aname');"
                + "name.appendChild(el('div','n',app.label));"
                + "name.appendChild(el('div','p',pinned?pkg:pkg+' · 自动补齐'));"
                + "row.appendChild(name);"
                + "if(pinned){"
                + "var up=el('button','mini','↑');up.title='上移';"
                + "up.addEventListener('click',function(){movePin(idx,-1)});"
                + "var dn=el('button','mini','↓');dn.title='下移';"
                + "dn.addEventListener('click',function(){movePin(idx,1)});"
                + "var rm=el('button','mini','✕');rm.title='取消固定';"
                + "rm.addEventListener('click',function(){"
                + "post({action:'dock_remove',pkg:pkg})});"
                + "row.appendChild(up);row.appendChild(dn);row.appendChild(rm)}"
                + "return row}"
                + "function renderDock(){var box=document.getElementById('dock');"
                + "box.innerHTML='';"
                + "if(S.pins.length===0)box.appendChild(el('p','hint',"
                + "'尚未固定任何应用——在下方「全部应用」里点「固定」添加。'));"
                + "S.pins.forEach(function(pkg,i){"
                + "box.appendChild(dockRow(pkg,i,true))});"
                + "var line=el('div','insertline');line.id='insertLine';"
                + "box.appendChild(line);"
                + "var auto=document.getElementById('autofill');auto.innerHTML='';"
                + "var fill=S.dock.filter(function(p){return S.pins.indexOf(p)<0});"
                + "if(fill.length){var wrap=el('div','docklist');"
                + "wrap.style.marginTop='8px';"
                + "fill.forEach(function(pkg){"
                + "wrap.appendChild(dockRow(pkg,-1,false))});"
                + "auto.appendChild(wrap)}}"
                + "function movePin(idx,dir){var pins=S.pins.slice();"
                + "var to=idx+dir;if(to<0||to>=pins.length)return;"
                + "var t=pins[idx];pins[idx]=pins[to];pins[to]=t;"
                + "post({action:'dock_set',pins:pins.join(',')})}"
                + "function renderApps(){var box=document.getElementById('apps');"
                + "var filter=document.getElementById('filter').value.trim();"
                + "box.innerHTML='';var full=S.pins.length>=6;"
                + "S.apps.forEach(function(app){"
                + "if(filter&&app.label.indexOf(filter)<0"
                + "&&app.pkg.indexOf(filter)<0)return;"
                + "var pinned=S.pins.indexOf(app.pkg)>=0;"
                + "var row=el('div','approw');"
                + "var icon=el('span','aicon',app.label.charAt(0)||'?');"
                + "icon.style.background=colorOf(app.pkg);row.appendChild(icon);"
                + "var name=el('div','aname');"
                + "name.appendChild(el('div','n',app.label));"
                + "name.appendChild(el('div','p',app.pkg));row.appendChild(name);"
                + "var b=el('button','mini'+(pinned?' on':''),"
                + "pinned?'已固定':'＋ 固定');"
                + "if(!pinned&&full)b.disabled=true;"
                + "b.addEventListener('click',function(){post({action:pinned"
                + "?'dock_remove':'dock_add',pkg:app.pkg})});"
                + "row.appendChild(b);box.appendChild(row)})}"
                + "var PREV={0:'linear-gradient(135deg,#0b1026,#1b2a5e 55%,#3b1d5e)',"
                + "1:'linear-gradient(180deg,#02141c,#06303a 55%,#0a1f33)',"
                + "2:'linear-gradient(180deg,#2b1055,#7597de 60%,#ff7e5f)',"
                + "3:'linear-gradient(180deg,#0f2027,#203a43 60%,#2c5364)',"
                + "4:'radial-gradient(circle at 70% 20%,#2a3a7a,#05070f 70%)',"
                + "5:'linear-gradient(180deg,#0a2a4a,#0e5a7a 60%,#19b3a6)',"
                + "102:'radial-gradient(circle at 30% 30%,#3b1d5e,#05070f 75%)',"
                + "100:'linear-gradient(135deg,#f2994a,#eb5757 60%,#2d9cdb)',"
                + "101:'linear-gradient(135deg,#232526,#414345)'};"
                + "function renderWalls(){var box=document.getElementById('wallpapers');"
                + "box.innerHTML='';S.wallpapers.forEach(function(w){"
                + "var b=el('button','wall'+(w.id===S.wallpaper?' on':''));"
                + "var prev=el('div','prev');"
                + "prev.style.background=PREV[w.id]||PREV[0];"
                + "b.appendChild(prev);"
                + "b.appendChild(el('div','wname',"
                + "(w.id===S.wallpaper?'● ':'')+w.name));"
                + "b.addEventListener('click',function(){"
                + "if(w.id!==S.wallpaper)post({action:'wallpaper',id:w.id})});"
                + "box.appendChild(b)})}"
                + "var WLABELS=['天气','农历日期','网络状态','存储空间'];"
                + "function switchRow(label,on,fn){var row=el('div','switchrow');"
                + "row.appendChild(el('span','lab',label));"
                + "var b=el('button','switch'+(on?' on':''));"
                + "b.setAttribute('role','switch');"
                + "b.setAttribute('aria-checked',on?'true':'false');"
                + "b.addEventListener('click',function(){fn(!on)});"
                + "row.appendChild(b);return row}"
                + "function renderWidgets(){var box=document.getElementById('widgets');"
                + "box.innerHTML='';WLABELS.forEach(function(label,i){"
                + "box.appendChild(switchRow(label,(S.widgets&(1<<i))!==0,"
                + "function(on){var mask=on?(S.widgets|(1<<i))"
                + ":(S.widgets&~(1<<i));post({action:'widgets',mask:mask})}))});"
                + "var sel=document.getElementById('city');sel.innerHTML='';"
                + "S.cities.forEach(function(name,i){"
                + "var o=el('option',null,name);o.value=i;sel.appendChild(o)});"
                + "var oc=el('option',null,'自定义经纬度…');oc.value=-1;"
                + "sel.appendChild(oc);sel.value=S.weatherCity;"
                + "document.getElementById('customRow').hidden=S.weatherCity!==-1;"
                + "var ci=document.getElementById('custom');"
                + "if(document.activeElement!==ci)ci.value=S.weatherCustom||''}"
                + "function renderIdle(){var box=document.getElementById('idle');"
                + "box.innerHTML='';[[0,'关闭'],[1,'1 分钟'],[3,'3 分钟'],"
                + "[5,'5 分钟'],[10,'10 分钟']].forEach(function(o){"
                + "var b=el('button','chip'+(o[0]===S.idle?' on':''),o[1]);"
                + "b.addEventListener('click',function(){"
                + "if(o[0]!==S.idle)post({action:'idle',minutes:o[0]})});"
                + "box.appendChild(b)});"
                + "var dr=document.getElementById('dynamicRow');dr.innerHTML='';"
                + "dr.appendChild(switchRow('动态壁纸（停留 10 秒播放航拍）',"
                + "S.dynamic,function(on){"
                + "post({action:'dynamic',on:on?'1':'0'})}))}"
                // ---------- 拖拽：鼠标 HTML5 DnD + 触摸 Pointer Events ----------
                + "var dragPkg=null;"
                + "function orderWith(pkg,toIdx){var pins=S.pins.filter("
                + "function(p){return p!==pkg});"
                + "toIdx=Math.max(0,Math.min(pins.length,toIdx));"
                + "pins.splice(toIdx,0,pkg);return pins}"
                + "function saveOrder(pins){"
                + "if(pins.join(',')!==S.pins.join(','))"
                + "post({action:'dock_set',pins:pins.join(',')})}"
                + "function attachDrag(row,handle){"
                + "handle.addEventListener('pointerdown',function(e){"
                + "if(e.pointerType==='mouse'){row.draggable=true;return}"
                + "e.preventDefault();touchDrag(row,handle,e)});"
                + "row.addEventListener('dragstart',function(e){"
                + "dragPkg=row.getAttribute('data-pkg');"
                + "row.classList.add('dragging');"
                + "if(e.dataTransfer){e.dataTransfer.effectAllowed='move';"
                + "try{e.dataTransfer.setData('text/plain',dragPkg)}catch(x){}}});"
                + "row.addEventListener('dragend',function(){"
                + "row.draggable=false;row.classList.remove('dragging');"
                + "hideLine();dragPkg=null});"
                + "row.addEventListener('dragover',function(e){"
                + "if(!dragPkg)return;e.preventDefault();"
                + "var r=row.getBoundingClientRect();"
                + "var before=(e.clientY-r.top)<r.height/2;"
                + "var idx=S.pins.indexOf(row.getAttribute('data-pkg'))"
                + "+(before?0:1);showLine(idx)});"
                + "row.addEventListener('drop',function(e){"
                + "if(!dragPkg)return;e.preventDefault();"
                + "var r=row.getBoundingClientRect();"
                + "var before=(e.clientY-r.top)<r.height/2;"
                + "var idx=S.pins.indexOf(row.getAttribute('data-pkg'))"
                + "+(before?0:1);"
                + "var from=S.pins.indexOf(dragPkg);"
                + "if(from>=0&&from<idx)idx--;"
                + "saveOrder(orderWith(dragPkg,idx))})}"
                + "function rowStep(){var box=document.getElementById('dock');"
                + "var rows=box.querySelectorAll('.dockrow');"
                + "if(rows.length<2)return 72;"
                + "return rows[1].offsetTop-rows[0].offsetTop}"
                + "function showLine(idx){var line=document.getElementById('insertLine');"
                + "if(!line)return;var box=document.getElementById('dock');"
                + "var rows=box.querySelectorAll('.dockrow');"
                + "var y;if(idx>=rows.length&&rows.length)"
                + "y=rows[rows.length-1].offsetTop+rows[rows.length-1].offsetHeight+4;"
                + "else if(rows[idx])y=rows[idx].offsetTop-4;else y=0;"
                + "line.style.top=y+'px';line.style.display='block'}"
                + "function hideLine(){var line=document.getElementById('insertLine');"
                + "if(line)line.style.display='none'}"
                + "function touchDrag(row,handle,e){"
                + "var pkg=row.getAttribute('data-pkg');"
                + "var box=document.getElementById('dock');"
                + "var step=rowStep();var startY=e.clientY;"
                + "var from=S.pins.indexOf(pkg);var to=from;"
                + "row.classList.add('dragging');"
                + "try{handle.setPointerCapture(e.pointerId)}catch(x){}"
                + "function move(ev){var dy=ev.clientY-startY;"
                + "row.style.transform='translateY('+dy+'px)';"
                + "row.style.zIndex='3';row.style.position='relative';"
                + "to=Math.max(0,Math.min(S.pins.length-1,"
                + "from+Math.round(dy/step)));"
                + "showLine(to>from?to+1:to)}"
                + "function up(){handle.removeEventListener('pointermove',move);"
                + "handle.removeEventListener('pointerup',up);"
                + "handle.removeEventListener('pointercancel',up);"
                + "row.style.transform='';row.style.zIndex='';"
                + "row.style.position='';row.classList.remove('dragging');"
                + "hideLine();saveOrder(orderWith(pkg,to))}"
                + "handle.addEventListener('pointermove',move);"
                + "handle.addEventListener('pointerup',up);"
                + "handle.addEventListener('pointercancel',up)}"
                // ---------- 其他控件 ----------
                + "document.getElementById('filter').addEventListener('input',"
                + "function(){if(S)renderApps()});"
                + "document.getElementById('renameBtn').addEventListener('click',"
                + "function(){var name=document.getElementById('rename').value.trim();"
                + "if(!name){toast('档案名不能为空');return}"
                + "post({action:'profile_rename',id:S.profile,name:name})});"
                + "document.getElementById('city').addEventListener('change',"
                + "function(e){var idx=parseInt(e.target.value,10);"
                + "if(idx===-1){document.getElementById('customRow').hidden=false;"
                + "document.getElementById('custom').focus();return}"
                + "post({action:'weather_city',idx:idx})});"
                + "document.getElementById('customBtn').addEventListener('click',"
                + "function(){post({action:'weather_city',idx:-1,"
                + "custom:document.getElementById('custom').value})});"
                + "load();";
    }
}
