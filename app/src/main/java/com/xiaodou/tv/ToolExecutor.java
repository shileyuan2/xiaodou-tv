package com.xiaodou.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 工具执行器：把大模型给的 function call 真正落地成电视上的动作。
 * 也是"能不能干活"的全部关键所在。
 */
public class ToolExecutor {

    public interface Ui {
        void showCard(String title, String content);

        void toast(String msg);
    }

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build();

    /** 提供给大模型的工具定义 */
    public static JSONArray toolSchema() {
        try {
            JSONArray arr = new JSONArray();
            arr.put(tool("open_app", "打开电视上的某个应用，比如 B站、爱奇艺、优酷、电视家",
                    prop("app_name", "应用名称，中文即可，例如\"哔哩哔哩\"")));
            arr.put(tool("list_apps", "列出电视上已安装的应用，用于确认名字", new JSONObject()));
            arr.put(tool("press_key", "模拟按下一个遥控器按键",
                    enumProp("key", "按键", new String[]{
                            "up", "down", "left", "right", "enter", "back", "home",
                            "play_pause", "next", "prev", "volume_up", "volume_down", "mute"})));
            arr.put(tool("set_volume", "把音量设置为某个百分比",
                    numProp("percent", "0 到 100")));
            arr.put(tool("open_url", "用浏览器或对应应用打开一个网址",
                    prop("url", "完整网址，https 开头")));
            arr.put(tool("web_request", "调用任意 HTTP 接口，用于查数据、调第三方 API",
                    merge(prop("url", "完整地址"),
                            enumProp("method", "请求方法", new String[]{"GET", "POST", "PUT", "DELETE"}),
                            prop("body", "请求体，JSON 或表单，可选"),
                            prop("headers_json", "额外请求头，JSON 对象字符串，可选"))));
            arr.put(tool("input_text", "把文字输入到当前界面的输入框里（需要无障碍权限）",
                    prop("text", "要输入的文字")));
            arr.put(tool("show_card", "在电视屏幕上显示一张信息卡片，用于展示结果",
                    merge(prop("title", "标题"), prop("content", "正文内容"))));
            arr.put(tool("get_time", "获取当前日期时间", new JSONObject()));
            arr.put(tool("speak", "只说一句话给用户听，不做事", prop("text", "要说的话")));
            return arr;
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    // ---------- schema 小工具 ----------
    private static JSONObject tool(String name, String desc, JSONObject props) throws Exception {
        JSONObject params = new JSONObject();
        params.put("type", "object");
        params.put("properties", props);
        params.put("required", new JSONArray());
        return new JSONObject()
                .put("type", "function")
                .put("function", new JSONObject()
                        .put("name", name)
                        .put("description", desc)
                        .put("parameters", params));
    }

    private static JSONObject prop(String n, String d) {
        try {
            return new JSONObject().put(n, new JSONObject().put("type", "string").put("description", d));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static JSONObject numProp(String n, String d) {
        try {
            return new JSONObject().put(n, new JSONObject().put("type", "number").put("description", d));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static JSONObject enumProp(String n, String d, String[] vals) {
        try {
            return new JSONObject().put(n, new JSONObject()
                    .put("type", "string").put("description", d)
                    .put("enum", new JSONArray(java.util.Arrays.asList(vals))));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static JSONObject merge(JSONObject... parts) {
        JSONObject out = new JSONObject();
        for (JSONObject p : parts) {
            java.util.Iterator<String> it = p.keys();
            while (it.hasNext()) {
                String k = it.next();
                try {
                    out.put(k, p.get(k));
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }

    // ---------- 执行 ----------
    public static String execute(Activity act, String name, JSONObject args, Ui ui) {
        try {
            switch (name) {
                case "open_app":
                    return openApp(act, args.optString("app_name", ""));
                case "list_apps":
                    return listApps(act);
                case "press_key":
                    return pressKey(act, args.optString("key", "enter"));
                case "set_volume":
                    return setVolume(act, (int) args.optDouble("percent", 50));
                case "open_url":
                    return openUrl(act, args.optString("url", ""));
                case "web_request":
                    return webRequest(args.optString("url", ""), args.optString("method", "GET"),
                            args.optString("body", ""), args.optString("headers_json", ""));
                case "input_text":
                    return inputText(act, args.optString("text", ""));
                case "show_card":
                    if (ui != null) ui.showCard(args.optString("title", ""), args.optString("content", ""));
                    return "已在屏幕显示";
                case "get_time":
                    return new SimpleDateFormat("yyyy年M月d日 EEEE HH:mm", Locale.CHINA)
                            .format(new Date());
                case "speak":
                    if (ui != null) ui.showCard("", args.optString("text", ""));
                    return "已说";
                default:
                    return "未知工具: " + name;
            }
        } catch (Exception e) {
            return "执行失败: " + e.getMessage();
        }
    }

    private static String openApp(Activity act, String want) {
        if (want == null || want.trim().isEmpty()) return "没给应用名";
        PackageManager pm = act.getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        String target = want.trim().toLowerCase(Locale.getDefault());
        ApplicationInfo best = null;
        int bestScore = 0;
        for (ApplicationInfo ai : apps) {
            String label = pm.getApplicationLabel(ai).toString();
            String lower = label.toLowerCase(Locale.getDefault());
            int score = 0;
            if (lower.equals(target)) score = 100;
            else if (lower.contains(target) || target.contains(lower)) score = 60;
            else if (matchPinyinHint(lower, target)) score = 40;
            if (score > bestScore) {
                bestScore = score;
                best = ai;
            }
        }
        if (best == null) return "没找到叫\"" + want + "\"的应用，可以用 list_apps 看看有什么";

        Intent i = pm.getLaunchIntentForPackage(best.packageName);
        if (i == null) return pm.getApplicationLabel(best) + " 没有可启动的界面";
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        act.startActivity(i);
        return "已打开 " + pm.getApplicationLabel(best);
    }

    private static boolean matchPinyinHint(String label, String target) {
        // 简易别名表，覆盖电视上最常见的一批
        String[][] alias = {
                {"哔哩哔哩", "bilibili,小破站,b站"}, {"爱奇艺", "iqiyi,奇异果"},
                {"腾讯视频", "tencent,云视听极光,极光"}, {"优酷", "youku,酷喵"},
                {"芒果tv", "mgtv,芒果"}, {"云视听", "云视听,moretv"},
                {"当贝", "dangbei"}, {"电视家", "电视家"}, {"cibn", "cibn,未来电视"},
                {"网易云", "网易云音乐"}, {"qq音乐", "qqmusic"}
        };
        for (String[] a : alias) {
            if (a[0].equalsIgnoreCase(label) || label.contains(a[0])) {
                for (String s : a[1].split(",")) {
                    if (target.contains(s.trim().toLowerCase(Locale.getDefault()))) return true;
                }
            }
        }
        return false;
    }

    private static String listApps(Activity act) {
        PackageManager pm = act.getPackageManager();
        List<String> names = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (pm.getLaunchIntentForPackage(ai.packageName) != null) {
                names.add(pm.getApplicationLabel(ai).toString());
            }
        }
        Collections.sort(names);
        if (names.size() > 50) names = names.subList(0, 50);
        return new JSONArray(names).toString();
    }

    private static String pressKey(Activity act, String key) {
        AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
        switch (key) {
            case "volume_up":
            case "volume_down":
            case "mute": {
                int dir = key.equals("volume_up") ? AudioManager.ADJUST_RAISE
                        : key.equals("volume_down") ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_TOGGLE_MUTE;
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI);
                return "音量已调整";
            }
            case "play_pause":
            case "next":
            case "prev": {
                int code = key.equals("play_pause") ? KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                        : key.equals("next") ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PREVIOUS;
                long t = android.os.SystemClock.uptimeMillis();
                am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
                am.dispatchMediaKeyEvent(new KeyEvent(t, t + 1, KeyEvent.ACTION_UP, code, 0));
                return "已发送媒体键";
            }
            case "home":
                return VoiceKeyService.globalAction(
                        android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                        ? "已回主页" : "需要无障碍服务";
            case "back":
                return VoiceKeyService.globalAction(
                        android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                        ? "已返回" : "需要无障碍服务";
            case "enter":
                return VoiceKeyService.clickFocused() ? "已确认" : "当前没有可点击的焦点";
            case "down":
            case "right":
                return VoiceKeyService.scroll(true) ? "已向下滚动" : "当前界面不支持滚动";
            case "up":
            case "left":
                return VoiceKeyService.scroll(false) ? "已向上滚动" : "当前界面不支持滚动";
            default:
                return "不认识的按键";
        }
    }

    private static String setVolume(Activity act, int percent) {
        AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int v = (int) Math.round(max * (Math.max(0, Math.min(100, percent)) / 100.0));
        am.setStreamVolume(AudioManager.STREAM_MUSIC, v, AudioManager.FLAG_SHOW_UI);
        return "音量设为 " + percent + "%";
    }

    private static String openUrl(Activity act, String url) {
        if (url == null || !url.startsWith("http")) return "网址不合法";
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        act.startActivity(i);
        return "已打开网页";
    }

    private static String inputText(Activity act, String text) {
        boolean ok = VoiceKeyService.inputToFocus(text);
        return ok ? "已输入" : "输入失败：请确认无障碍服务已开启，且当前有输入框获得焦点";
    }

    private static String webRequest(String url, String method, String body, String headersJson) {
        if (url == null || !url.startsWith("http")) return "地址不合法";
        try {
            Request.Builder rb = new Request.Builder().url(url);
            if (headersJson != null && headersJson.trim().startsWith("{")) {
                JSONObject h = new JSONObject(headersJson);
                java.util.Iterator<String> it = h.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    rb.addHeader(k, h.optString(k));
                }
            }
            RequestBody rb2 = null;
            if (body != null && body.length() > 0 && !method.equalsIgnoreCase("GET")) {
                rb2 = RequestBody.create(body, MediaType.parse(
                        headersJson != null && headersJson.contains("json")
                                ? "application/json; charset=utf-8"
                                : "text/plain; charset=utf-8"));
            }
            rb.method(method.toUpperCase(Locale.ROOT), rb2);
            try (Response r = HTTP.newCall(rb.build()).execute()) {
                String s = r.body() != null ? r.body().string() : "";
                if (s.length() > 1800) s = s.substring(0, 1800) + "...(截断)";
                return "HTTP " + r.code() + "\n" + s;
            }
        } catch (Exception e) {
            return "请求失败: " + e.getMessage();
        }
    }
}
