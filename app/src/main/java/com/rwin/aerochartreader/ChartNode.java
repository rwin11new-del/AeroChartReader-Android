package com.rwin.aerochartreader;

import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/**
 * 树节点：对应 WPF 版的 TreeViewItem。
 * header 不含表情前缀；searchText() 复刻 C# 版 Header（字符串或 StackPanel 拼接）的文本。
 */
public class ChartNode {
    public boolean isFolder;
    public String header = "";
    /** 终端航图目录：追加在文件夹名后的机场中文名（C# 版 StackPanel 第二个 TextBlock） */
    public String aptSuffix;
    public final List<ChartNode> children = new ArrayList<>();
    /** PDF 叶节点的 SAF document uri */
    public Uri docUri;
    public String fileName;
    public boolean visible = true;
    public boolean expanded = false;

    public String searchText() {
        if (isFolder) {
            StringBuilder sb = new StringBuilder();
            sb.append("📁 ").append(header);
            if (aptSuffix != null && !aptSuffix.isEmpty()) sb.append(aptSuffix);
            return sb.toString();
        }
        return "📄 " + header;
    }
}