package com.xiaodou.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * 对话存档：把最近若干轮问答落到本地文件，关掉 App 再打开也能接着聊。
 * 只存 user / assistant 的纯文本，工具调用链不落盘，避免下次请求时断链导致 400。
 *
 * 存档策略（v7.1 起）：
 *  - 上限放宽到 400 条纯文本（约 200 轮），一天聊下来不会被截掉
 *  - 先写 .tmp 再改名，断电/被杀不会把老文件写成半截
 *  - 额外留一份 .bak，主文件读坏了自动回退
 */
public class HistoryStore {

    private static final String FILE = "chat_history.json";
    private static final String BAK = "chat_history.bak";
    /** 最多保留多少条纯文本消息（一问一答算两条） */
    private static final int MAX_MSGS = 400;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static File file(Context c) {
        return new File(c.getFilesDir(), FILE);
    }

    private static File bak(Context c) {
        return new File(c.getFilesDir(), BAK);
    }

    public static void save(Context c, List<JSONObject> history) {
        JSONArray arr = new JSONArray();
        try {
            for (JSONObject m : history) {
                String role = m.optString("role");
                if (!"user".equals(role) && !"assistant".equals(role)) continue;
                String content = m.optString("content", "");
                if (content.trim().isEmpty()) continue;
                arr.put(new JSONObject().put("role", role).put("content", content));
            }
            while (arr.length() > MAX_MSGS) arr.remove(0);
            byte[] data = arr.toString().getBytes(UTF8);

            File target = file(c);
            File tmp = new File(c.getFilesDir(), FILE + ".tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            fos.write(data);
            fos.flush();
            fos.getFD().sync();
            fos.close();
            // 留一份备份，再原子替换
            try {
                if (target.exists() && target.length() > 0) {
                    byte[] old = readAll(target);
                    FileOutputStream b = new FileOutputStream(bak(c));
                    b.write(old);
                    b.flush();
                    b.getFD().sync();
                    b.close();
                }
            } catch (Throwable ignore) {
            }
            if (!tmp.renameTo(target)) {
                FileOutputStream direct = new FileOutputStream(target);
                direct.write(data);
                direct.flush();
                direct.getFD().sync();
                direct.close();
                tmp.delete();
            }
        } catch (Throwable t) {
            App.log(c, "存档对话失败: " + t);
        }
    }

    public static List<JSONObject> load(Context c) {
        List<JSONObject> out = parse(file(c), c);
        if (out.isEmpty()) out = parse(bak(c), c);
        return out;
    }

    private static List<JSONObject> parse(File f, Context c) {
        List<JSONObject> out = new ArrayList<>();
        if (f == null || !f.exists() || f.length() == 0) return out;
        try {
            JSONArray arr = new JSONArray(new String(readAll(f), UTF8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject m = arr.optJSONObject(i);
                if (m == null) continue;
                String role = m.optString("role");
                String content = m.optString("content", "");
                if (content.trim().isEmpty()) continue;
                out.add(new JSONObject().put("role", role).put("content", content));
            }
        } catch (Throwable t) {
            App.log(c, "读档失败(" + f.getName() + "): " + t);
        }
        return out;
    }

    private static byte[] readAll(File f) throws Exception {
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        byte[] buf = new byte[(int) raf.length()];
        raf.readFully(buf);
        raf.close();
        return buf;
    }

    public static int count(Context c) {
        return load(c).size();
    }

    public static void clear(Context c) {
        for (File f : new File[]{file(c), bak(c)}) {
            if (f.exists()) f.delete();
        }
    }
}
