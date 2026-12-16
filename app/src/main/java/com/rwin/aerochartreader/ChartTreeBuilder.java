package com.rwin.aerochartreader;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 SAF 目录树构建航图目录树。
 * 逻辑 1:1 移植自 WPF 版 MainWindow.xaml.cs 的
 * LoadDirectoriesAndPdfs / LoadTerminalCharts / LoadGeneralDocCharts / GetOrCreateFolderNode。
 */
public class ChartTreeBuilder {

    private static final String DIR_MIME = "vnd.android.document/directory";
    private static final Pattern GENERAL_DOC_PATTERN =
            Pattern.compile("^(\\d+(?:\\.\\d+)*[a-zA-Z]*)(.*)\\.pdf$", Pattern.CASE_INSENSITIVE);

    private final ContentResolver cr;

    public ChartTreeBuilder(Context ctx) {
        cr = ctx.getContentResolver();
    }

    static class Child {
        Uri uri;
        String name;
        String mimeType;
    }

    public List<ChartNode> buildTree(Uri treeUri) {
        List<ChartNode> roots = new ArrayList<>();
        String rootName = rootDisplayName(treeUri);
        loadDir(treeUri, rootName, roots, null);
        return roots;
    }

    private String rootDisplayName(Uri treeUri) {
        String id = DocumentsContract.getDocumentId(treeUri);
        int idx = id.lastIndexOf('/');
        String leaf = idx >= 0 ? id.substring(idx + 1) : id;
        // 尝试取真实显示名
        try {
            Cursor c = cr.query(treeUri,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null);
            if (c != null) {
                if (c.moveToFirst()) leaf = c.getString(0);
                c.close();
            }
        } catch (Exception ignored) {
        }
        return leaf;
    }

    private List<Child> listChildren(Uri treeUri) {
        List<Child> out = new ArrayList<>();
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri, DocumentsContract.getDocumentId(treeUri));
        try (Cursor c = cr.query(childrenUri,
                new String[]{
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE},
                null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    Child ch = new Child();
                    ch.uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0));
                    ch.name = c.getString(1);
                    ch.mimeType = c.getString(2);
                    out.add(ch);
                }
                c.close();
            }
        } catch (Exception ignored) {
        }
        java.util.Collections.sort(out, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    /** 对应 C# LoadDirectoriesAndPdfs(dirPath, items, parentNode) */
    private void loadDir(Uri dirUri, String dirName, List<ChartNode> items, ChartNode parentNode) {
        List<Child> children = listChildren(dirUri);

        // 先递归子目录
        for (Child ch : children) {
            if (DIR_MIME.equals(ch.mimeType)) {
                ChartNode folderNode = getOrCreateFolderNode(items, ch.name);
                loadDir(ch.uri, ch.name, folderNode.children, folderNode);
            }
        }

        // 找 Charts.csv（C# File.Exists 在 Windows 上不区分大小写，这里同样不区分）
        Child csv = null;
        for (Child ch : children) {
            if (ch.name != null && ch.name.equalsIgnoreCase("Charts.csv")) {
                csv = ch;
                break;
            }
        }

        if (csv != null) {
            String aptName = loadTerminalCharts(items, csv, dirName, children);
            if (aptName != null && !aptName.isEmpty() && parentNode != null) {
                String cleaned = aptName.replace("/", "").replace(" ", "");
                boolean alreadyHasName =
                        (parentNode.aptSuffix != null && parentNode.aptSuffix.equals(cleaned))
                                || (parentNode.aptSuffix == null && parentNode.header.contains(cleaned));
                if (!alreadyHasName && !cleaned.isEmpty()) {
                    parentNode.aptSuffix = cleaned;
                }
            }
        } else {
            loadGeneralDocCharts(items, children);
        }
    }

    /** 对应 C# LoadTerminalCharts：解析 GBK 编码的 Charts.csv 并按类别归组 PDF */
    private String loadTerminalCharts(List<ChartNode> items, Child csv, String dirName, List<Child> children) {
        Map<String, String[]> chartMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        String airportChineseName = "";

        try (InputStream in = cr.openInputStream(csv.uri)) {
            if (in != null) {
                String content = readAllAsString(in, "GBK");
                String[] lines = content.split("\r\n|\r|\n");
                int nameIndex = 0, pageIndex = 1, typeIndex = -1, aptNameIndex = -1;

                if (lines.length > 0) {
                    String[] headers = lines[0].split(",", -1);
                    for (int i = 0; i < headers.length; i++) {
                        String headerText = trimChars(headers[i], "\" \t");
                        if (headerText.equalsIgnoreCase("ChartName")) nameIndex = i;
                        if (headerText.equalsIgnoreCase("PAGE_NUMBER")) pageIndex = i;
                        if (headerText.equalsIgnoreCase("ChartTypeEx_CH")) typeIndex = i;
                        if (headerText.equalsIgnoreCase("AptName_CH")) aptNameIndex = i;
                    }
                }

                for (int i = 1; i < lines.length; i++) {
                    if (lines[i] == null || lines[i].trim().isEmpty()) continue;
                    String[] parts = lines[i].split(",", -1);
                    if (parts.length > Math.max(nameIndex, pageIndex)) {
                        String chartName = trimQuotes(parts[nameIndex].trim());
                        String pageNum = trimQuotes(parts[pageIndex].trim());
                        String chartType = (typeIndex >= 0 && parts.length > typeIndex)
                                ? trimQuotes(parts[typeIndex].trim()) : "";

                        if (aptNameIndex >= 0 && parts.length > aptNameIndex) {
                            String aptName = trimQuotes(parts[aptNameIndex].trim());
                            if (!aptName.isEmpty() && airportChineseName.isEmpty()) {
                                airportChineseName = aptName;
                            }
                        }

                        if (airportChineseName.isEmpty() && chartType.contains("机场细则")) {
                            airportChineseName = chartName;
                        }

                        if (!pageNum.isEmpty()) {
                            chartMap.put(pageNum, new String[]{chartName, chartType});
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }

        String prefix = dirName + "-";
        Map<String, ChartNode> dynamicCategories = new LinkedHashMap<>();

        for (Child ch : children) {
            if (ch.name == null || !ch.name.toLowerCase(Locale.ROOT).endsWith(".pdf")) continue;
            String fileNameWithoutExt = ch.name.substring(0, ch.name.length() - 4);
            ChartNode pdfNode = new ChartNode();
            pdfNode.docUri = ch.uri;
            pdfNode.fileName = ch.name;
            String exactCategory = "未分类航图";

            if (fileNameWithoutExt.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) {
                String pageNum = fileNameWithoutExt.substring(prefix.length());
                String[] info = chartMap.get(pageNum);
                if (info != null) {
                    pdfNode.header = info[0];
                    if (info[1] != null && !info[1].trim().isEmpty()) exactCategory = info[1];
                } else {
                    pdfNode.header = fileNameWithoutExt;
                }
            } else {
                pdfNode.header = fileNameWithoutExt;
                exactCategory = "机场细则";
            }

            ChartNode category = dynamicCategories.get(exactCategory);
            if (category == null) {
                category = new ChartNode();
                category.isFolder = true;
                category.header = exactCategory;
                category.expanded = false;
                dynamicCategories.put(exactCategory, category);
            }

            if ("机场细则".equals(exactCategory)) {
                category.children.add(0, pdfNode);
            } else {
                category.children.add(pdfNode);
            }
        }

        items.addAll(dynamicCategories.values());
        return airportChineseName;
    }

    /** 对应 C# LoadGeneralDocCharts：按 "_" 前缀分类 + 数字层级建文件夹 */
    private void loadGeneralDocCharts(List<ChartNode> items, List<Child> children) {
        for (Child ch : children) {
            if (ch.name == null || !ch.name.toLowerCase(Locale.ROOT).endsWith(".pdf")) continue;
            String fileName = ch.name;
            ChartNode pdfNode = new ChartNode();
            pdfNode.header = fileName;
            pdfNode.docUri = ch.uri;
            pdfNode.fileName = fileName;

            int underscoreIndex = fileName.indexOf('_');
            if (underscoreIndex <= 0) {
                items.add(pdfNode);
                continue;
            }

            String category = fileName.substring(0, underscoreIndex);
            String restOfName = fileName.substring(underscoreIndex + 1);
            ChartNode currentParentNode = getOrCreateFolderNode(items, category);
            Matcher match = GENERAL_DOC_PATTERN.matcher(restOfName);

            if (match.matches()) {
                String numberPart = match.group(1);
                String[] parts = numberPart.split("\\.");
                String currentPrefix = category;
                for (int i = 0; i < parts.length - 1; i++) {
                    currentPrefix += (i == 0) ? "_" + parts[i] : "." + parts[i];
                    currentParentNode = getOrCreateFolderNode(currentParentNode.children, currentPrefix);
                }
            }
            currentParentNode.children.add(pdfNode);
        }
    }

    /** 对应 C# GetOrCreateFolderNode */
    private ChartNode getOrCreateFolderNode(List<ChartNode> items, String folderName) {
        for (ChartNode item : items) {
            if (item.isFolder && item.header.equals(folderName)) return item;
        }
        ChartNode newNode = new ChartNode();
        newNode.isFolder = true;
        newNode.header = folderName;
        newNode.expanded = false;
        items.add(newNode);
        return newNode;
    }

    private static String readAllAsString(InputStream in, String charset) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toString(charset);
    }

    private static String trimChars(String s, String chars) {
        int start = 0, end = s.length();
        while (start < end && chars.indexOf(s.charAt(start)) >= 0) start++;
        while (end > start && chars.indexOf(s.charAt(end - 1)) >= 0) end--;
        return s.substring(start, end);
    }

    private static String trimQuotes(String s) {
        int start = 0, end = s.length();
        while (start < end && s.charAt(start) == '"') start++;
        while (end > start && s.charAt(end - 1) == '"') end--;
        return s.substring(start, end);
    }
}