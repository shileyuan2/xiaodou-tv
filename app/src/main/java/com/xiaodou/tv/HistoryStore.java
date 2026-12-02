package com.xiaodou.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * 对话存档：把最近几轮问答落到本地文件，关掉 App 再打开也能接着聊。
 * 只存 user / assistant 的纯文本，工具调用链不落盘，避免下次请求时断链导致 400。
 */
public class HistoryStore {

    private static final String FILE = "chat_history.json";
    /** 最多保留多少条纯文本消息（一问一答算两条） */
    private static final int MAX_MSGS = 30;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static File file(Context c) {
        return new File(c.getFilesDir(), FILE);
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
            FileOutputStream fos = new FileOutputStream(file(c));
            fos.write(arr.toString().getBytes(UTF8));
            fos.flush();
            fos.close();
        } catch (Throwable t) {
            App.log(c, "存档对话失败: " + t);
        }
    }

    public static List<JSONObject> load(Context c) {
        List<JSONObject> out = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return out;
        try {
            RandomAccessFile raf = new RandomAccessFile(f, "r");
            byte[] buf = new byte[(int) raf.length()];
            raf.readFully(buf);
            raf.close();
            JSONArray arr = new JSONArray(new String(buf, UTF8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject m = arr.optJSONObject(i);
                if (m == null) continue;
                String role = m.optString("role");
                String content = m.optString("content", "");
                if (content.trim().isEmpty()) continue;
                out.add(new JSONObject().put("role", role).put("content", content));
            }
        } catch (Throwable t) {
            App.log(c, "读档失败: " + t);
        }
        return out;
    }

    public static int count(Context c) {
        return load(c).size();
    }

    public static void clear(Context c) {
        File f = file(c);
        if (f.exists() && !f.delete()) {
            try {
                new FileOutputStream(f).close();
            } catch (IOException ignore) {
            }
        }
    }
}
