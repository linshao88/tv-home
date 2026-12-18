package com.linshao.tvhome;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 隐私清理候选扫描：只列广告 / 推送 / 内容推荐 / 数据统计类系统应用。
 *
 * 安全边界（硬性排除，永不列出）：
 * - 灵控等桌面本体（所有响应 HOME 的包）、信号源 com.tcl.tv / com.tcl.tvinput
 * - com.tcl.suspension（遥控器信源菜单，看似无用、禁了切不了 HDMI）
 * - com.tcl.systemserver、com.tcl.ttvs（系统更新）、设置、应用商店本体
 * - 遥控器服务、输入法、系统安装器、SystemUI、Play 服务
 * 只扫描系统应用，用户自己装的应用不列。默认不勾选、不自动禁用。
 */
final class Privacy {

    static class Candidate {
        String pkg;
        String label;
        String reason;
        boolean enabled;
        boolean known;
    }

    /** 已知清单：包名 -> 用途说明（社区 TCL debloat 清单交叉核对，2026-12）。 */
    private static final Map<String, String> KNOWN =
            new LinkedHashMap<String, String>();

    static {
        KNOWN.put("com.tcl.bootadservice", "开机广告服务");
        KNOWN.put("com.tcl.messagebox", "推送消息 / 促销通知");
        KNOWN.put("com.tcl.article.news", "头条新闻 / 首页资讯推荐位");
        KNOWN.put("com.tcl.waterfall.overseas", "内容推荐瀑布流");
        KNOWN.put("com.tcl.tv.tclhome_passive", "开机向主页推送 TCL 内容（非信号源本体）");
        KNOWN.put("com.tcl.channelplus", "广告支持的免费频道");
        KNOWN.put("com.tcl.tv.plus", "广告支持的免费频道（非信号源本体）");
        KNOWN.put("com.tcl.dashboard", "主页推广面板（谨慎：可能影响原桌面面板）");
        KNOWN.put("com.tcl.partnercustomizer", "主页推荐行定制（谨慎：可能影响原桌面推荐行）");
        KNOWN.put("com.tcl.bi", "数据统计（BI 分析上报）");
        KNOWN.put("com.tcl.logkit", "日志采集与上报");
        KNOWN.put("com.tcl.esticker", "商场演示贴纸");
        KNOWN.put("com.tcl.exhibit", "商场演示模式");
        KNOWN.put("com.tcl.usercenter", "账号登录提醒推送");
        KNOWN.put("com.google.android.tvrecommendations", "主页内容推荐行");
        KNOWN.put("com.google.android.feedback", "反馈与遥测上报");
        KNOWN.put("com.android.tv.feedbackconsent", "反馈数据上报");
        KNOWN.put("com.android.adservices.api", "广告服务（Privacy Sandbox）");
        KNOWN.put("com.google.android.partnersetup", "合作伙伴应用归因统计");
    }

    /** 永不列出的包（精确匹配）。 */
    private static final Set<String> BLOCK_EXACT = new HashSet<String>();

    static {
        BLOCK_EXACT.add("com.tcl.tv");          // 信号源 / Live TV
        BLOCK_EXACT.add("com.tcl.tvinput");     // 信号源输入
        BLOCK_EXACT.add("com.tcl.suspension");  // 遥控器信源菜单
        BLOCK_EXACT.add("com.tcl.systemserver");
        BLOCK_EXACT.add("com.tcl.ttvs");        // 系统更新
        BLOCK_EXACT.add("com.tcl.settings");
        BLOCK_EXACT.add("com.tcl.update");
        BLOCK_EXACT.add("com.tcl.versionupdateapp");
        BLOCK_EXACT.add("com.android.settings");
        BLOCK_EXACT.add("com.android.systemui");
        BLOCK_EXACT.add("com.android.vending"); // 应用商店本体
        BLOCK_EXACT.add("com.google.android.gms");
        BLOCK_EXACT.add("com.google.android.gsf");
        BLOCK_EXACT.add("android");
    }

    /** 永不列出的包名前缀。 */
    private static final String[] BLOCK_PREFIX = {
            "com.tcl.tvinput.",
            "com.android.inputmethod",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
    };

    /** 包名片段命中即排除（桌面 / 设置 / 商店 / 遥控 / 输入法等核心功能）。 */
    private static final String[] BLOCK_SEGMENT = {
            "launcher", "settings", "appmarket", "market", "store",
            "remote", "inputmethod", "keyboard", "suspension",
            "systemserver", "packageinstaller", "update",
    };

    private Privacy() {
    }

    static List<Candidate> scan(Context context) {
        PackageManager pm = context.getPackageManager();
        Set<String> homePackages = new HashSet<String>();
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            for (ResolveInfo info : pm.queryIntentActivities(home, 0)) {
                homePackages.add(info.activityInfo.packageName);
            }
        } catch (Exception ignored) {
        }
        List<ApplicationInfo> installed;
        try {
            installed = pm.getInstalledApplications(0);
        } catch (Exception e) {
            return new ArrayList<Candidate>();
        }
        List<Candidate> result = new ArrayList<Candidate>();
        for (ApplicationInfo ai : installed) {
            String pkg = ai.packageName;
            if (pkg == null || pkg.equals(context.getPackageName())) continue;
            boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
            if (!system) continue;
            if (isBlocked(pkg, homePackages)) continue;
            String reason = KNOWN.get(pkg);
            boolean known = reason != null;
            if (!known) {
                reason = keywordReason(pkg);
                if (reason == null) continue;
            }
            Candidate c = new Candidate();
            c.pkg = pkg;
            CharSequence label = null;
            try {
                label = ai.loadLabel(pm);
            } catch (Exception ignored) {
            }
            c.label = label != null && label.length() > 0 ? label.toString() : pkg;
            c.reason = reason;
            c.enabled = ai.enabled;
            c.known = known;
            result.add(c);
        }
        Collections.sort(result, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                if (a.known != b.known) return a.known ? -1 : 1;
                if (a.enabled != b.enabled) return a.enabled ? -1 : 1;
                return a.pkg.compareTo(b.pkg);
            }
        });
        return result;
    }

    private static boolean isBlocked(String pkg, Set<String> homePackages) {
        String lower = pkg.toLowerCase(java.util.Locale.US);
        if (BLOCK_EXACT.contains(lower)) return true;
        if (homePackages.contains(pkg)) return true; // 桌面本体
        for (String prefix : BLOCK_PREFIX) {
            if (lower.startsWith(prefix)) return true;
        }
        for (String segment : lower.split("\\.")) {
            for (String blocked : BLOCK_SEGMENT) {
                if (segment.equals(blocked) || segment.contains(blocked)) {
                    // 已知清单里的包不因片段误杀（如 tclhome_passive 不含上述词）
                    if (!KNOWN.containsKey(lower)) return true;
                }
            }
        }
        return false;
    }

    /** 按包名片段关键词判断类别；不命中返回 null。 */
    private static String keywordReason(String pkg) {
        String lower = pkg.toLowerCase(java.util.Locale.US);
        for (String segment : lower.split("\\.")) {
            if (segment.equals("ad") || segment.equals("ads")
                    || segment.contains("bootad")
                    || segment.contains("adservice")
                    || segment.contains("advertising")
                    || segment.contains("admanager")) {
                return "疑似广告服务（包名命中广告关键词）";
            }
            if (segment.contains("push") || segment.contains("messagebox")) {
                return "疑似推送服务（包名命中推送关键词）";
            }
            if (segment.contains("recommend") || segment.contains("waterfall")) {
                return "疑似内容推荐（包名命中推荐关键词）";
            }
            if (segment.contains("analytics") || segment.contains("telemetry")
                    || segment.contains("statistic") || segment.equals("bi")
                    || segment.contains("logkit") || segment.contains("feedback")) {
                return "疑似数据统计 / 上报（包名命中统计关键词）";
            }
            if (segment.contains("promo") || segment.contains("marketing")) {
                return "疑似推广服务（包名命中推广关键词）";
            }
            if (segment.contains("tracker") || segment.contains("tracking")
                    || segment.contains("umeng") || segment.contains("bugly")
                    || segment.contains("sensorsdata")
                    || segment.contains("growingio")) {
                return "疑似追踪统计（包名命中追踪关键词）";
            }
            if (segment.contains("esticker") || segment.contains("exhibit")) {
                return "疑似商场演示（包名命中演示关键词）";
            }
        }
        return null;
    }
}
