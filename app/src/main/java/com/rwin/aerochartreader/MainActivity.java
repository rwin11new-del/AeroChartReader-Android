package com.rwin.aerochartreader;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 航图阅读器 Android 版。
 * 功能 1:1 移植自 WPF 版（G:\ProJect\AeroChartReader）：
 *  - 顶部工具栏：设置按钮 + ICAO 检索框 + 搜索按钮
 *  - 左侧树形目录（SAF 文件夹） / 右侧 PDF 阅读区（pdf.js）
 *  - 明亮/暗黑高对比度主题
 *  - ChartReaderConfig.txt 配置持久化（filesDir 下，格式与桌面版一致：第0行路径，第1行暗黑布尔）
 */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_OPEN_TREE = 1001;
    private static final String SCHEME = "appchart";
    private static final String HOST = "local";
    private static final int MAX_CACHED_PDFS = 30;

    private View rootLayout, topToolbar, leftPanel, rightPanel;
    private TextView searchLabel, emptyHint;
    private EditText searchBox;
    private Button btnSettings, btnSearch;
    private RecyclerView treeView;
    private WebView pdfWebView;
    private ProgressBar treeProgress, pdfProgress;
    private TreeAdapter treeAdapter;

    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    private String treeUriStr = "";
    private boolean isDarkMode = false;
    private List<ChartNode> treeRoot = new ArrayList<>();
    private String currentPdfCacheName = null;

    // 设置对话框状态
    private AlertDialog settingsDialog;
    private View settingsRoot;
    private TextView pathLabel, pathText, themeLabel, radioLightView, radioDarkView;
    private Button btnBrowse, btnCancel, btnSave;
    private RadioGroup themeGroup;
    private String pendingTreeUri = "";

    // 主题色（与 WPF 版 ApplyTheme 一致）
    private int cWindowBg, cPanelBg, cLeftBg, cBorder, cText, cInputBg;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        rootLayout = findViewById(R.id.rootLayout);
        topToolbar = findViewById(R.id.topToolbar);
        leftPanel = findViewById(R.id.leftPanel);
        rightPanel = findViewById(R.id.rightPanel);
        searchLabel = findViewById(R.id.searchLabel);
        searchBox = findViewById(R.id.searchBox);
        btnSettings = findViewById(R.id.btnSettings);
        btnSearch = findViewById(R.id.btnSearch);
        treeView = findViewById(R.id.chartTreeView);
        pdfWebView = findViewById(R.id.pdfWebView);
        treeProgress = findViewById(R.id.treeProgress);
        pdfProgress = findViewById(R.id.pdfProgress);
        emptyHint = findViewById(R.id.emptyHint);

        treeAdapter = new TreeAdapter(this::onNodeClicked);
        treeView.setLayoutManager(new LinearLayoutManager(this));
        treeView.setAdapter(treeAdapter);

        initWebView();
        updateThemeColors();
        loadSavedConfig();
        applyTheme(isDarkMode);

        btnSettings.setOnClickListener(v -> openSettingsDialog());
        btnSearch.setOnClickListener(v -> doSearch());
        searchBox.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch();
                return true;
            }
            return false;
        });
    }

    // ==========================================
    // ★ 配置文件与设置保存（对应 C# LoadSavedConfig / OpenSettings_Click）
    // ==========================================
    private File configFile() {
        return new File(getFilesDir(), "ChartReaderConfig.txt");
    }

    private void loadSavedConfig() {
        File f = configFile();
        if (f.exists()) {
            try {
                List<String> lines = readLines(f);
                if (!lines.isEmpty()) {
                    String p = lines.get(0).trim();
                    if (!p.isEmpty()) treeUriStr = p;
                }
                if (lines.size() > 1) {
                    isDarkMode = Boolean.parseBoolean(lines.get(1).trim());
                }
            } catch (Exception ignored) {
            }
        }

        if (!TextUtils.isEmpty(treeUriStr)) {
            rebuildTree();
        } else {
            emptyHint.setVisibility(View.VISIBLE);
        }
    }

    private List<String> readLines(File f) throws IOException {
        List<String> out = new ArrayList<>();
        try (InputStream in = new FileInputStream(f)) {
            StringBuilder sb = new StringBuilder();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
            String all = sb.toString();
            for (String line : all.split("\r\n|\r|\n")) out.add(line);
        }
        return out;
    }

    private void writeConfig(String uri, boolean dark) {
        try (OutputStream out = new FileOutputStream(configFile())) {
            out.write((uri + "\n" + dark + "\n").getBytes("UTF-8"));
        } catch (Exception ignored) {
        }
    }

    private void openSettingsDialog() {
        View v = getLayoutInflater().inflate(R.layout.dialog_settings, null);
        settingsRoot = v.findViewById(R.id.settingsRoot);
        pathLabel = v.findViewById(R.id.pathLabel);
        pathText = v.findViewById(R.id.pathText);
        themeLabel = v.findViewById(R.id.themeLabel);
        themeGroup = v.findViewById(R.id.themeGroup);
        RadioButton radioLight = v.findViewById(R.id.radioLight);
        RadioButton radioDark = v.findViewById(R.id.radioDark);
        radioLightView = radioLight;
        radioDarkView = radioDark;
        btnBrowse = v.findViewById(R.id.btnBrowse);
        btnCancel = v.findViewById(R.id.btnCancel);
        btnSave = v.findViewById(R.id.btnSave);

        pendingTreeUri = treeUriStr;
        pathText.setText(pendingTreeUri.isEmpty() ? "（未选择）" : pendingTreeUri);
        if (isDarkMode) radioDark.setChecked(true);
        else radioLight.setChecked(true);

        settingsDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.settings_title)
                .setView(v)
                .create();

        // 实时预览主题（对应 C# ThemeRadio_Checked）
        themeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (settingsDialog != null && settingsDialog.isShowing()) {
                applyTheme(radioDark.isChecked());
            }
        });

        btnBrowse.setOnClickListener(v2 -> {
            try {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                startActivityForResult(intent, REQ_OPEN_TREE);
            } catch (Exception e) {
                Toast.makeText(this, "本机文件选择器不可用", Toast.LENGTH_SHORT).show();
            }
        });

        btnCancel.setOnClickListener(v2 -> settingsDialog.dismiss());

        btnSave.setOnClickListener(v2 -> {
            boolean newDark = radioDark.isChecked();
            String newPath = pendingTreeUri;
            boolean themeChanged = isDarkMode != newDark;
            boolean pathChanged = !newPath.equals(treeUriStr);

            isDarkMode = newDark;
            treeUriStr = newPath;
            writeConfig(treeUriStr, isDarkMode);

            if (themeChanged) applyTheme(isDarkMode);
            if (pathChanged) rebuildTree();

            settingsDialog.dismiss();
        });

        settingsDialog.show();
        applySettingsTheme(settingsDialog, isDarkMode);
        // 对话框弹出后 radio 初始化会触发监听，这里恢复正式主题
        applyTheme(isDarkMode);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN_TREE && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                }
                pendingTreeUri = uri.toString();
                if (pathText != null) {
                    pathText.setText(pendingTreeUri);
                }
            }
        }
    }

    // ==========================================
    // ★ 高对比度主题渲染引擎（对应 C# ApplyTheme）
    // ==========================================
    private void updateThemeColors() {
        cWindowBg = Color.parseColor("#F3F4F6");
        cPanelBg = Color.parseColor("#FFFFFF");
        cLeftBg = Color.parseColor("#FFFFFF");
        cBorder = Color.parseColor("#E5E7EB");
        cText = Color.parseColor("#333333");
        cInputBg = Color.parseColor("#FFFFFF");
    }

    private void applyTheme(boolean dark) {
        int windowBg = dark ? Color.parseColor("#1E1E1E") : cWindowBg;
        int panelBg = dark ? Color.parseColor("#252526") : cPanelBg;
        int leftBg = dark ? Color.parseColor("#181818") : cLeftBg;
        int borderColor = dark ? Color.parseColor("#3E3E42") : cBorder;
        int text = dark ? Color.WHITE : cText;
        int inputBg = dark ? Color.parseColor("#2D2D30") : cInputBg;

        rootLayout.setBackgroundColor(windowBg);
        topToolbar.setBackgroundColor(panelBg);
        leftPanel.setBackgroundColor(leftBg);
        rightPanel.setBackgroundColor(panelBg);
        // 右边框模拟（FrameLayout 无 border，用背景差即可，保持简洁）
        searchLabel.setTextColor(text);
        searchBox.setBackgroundColor(inputBg);
        searchBox.setTextColor(text);
        searchBox.setHintTextColor(Color.GRAY);
        searchBox.setBackgroundResource(0);

        treeAdapter.textColor = text;
        treeAdapter.selectedBgColor = dark
                ? Color.parseColor("#264F78") : Color.parseColor("#D6EBFF");
        treeAdapter.notifyDataSetChanged();

        getWindow().setStatusBarColor(dark ? Color.parseColor("#1E1E1E") : cWindowBg);

        // PDF 阅读区主题实时切换
        if (currentPdfCacheName != null && pdfWebView != null) {
            pdfWebView.evaluateJavascript("setTheme('" + (dark ? "dark" : "light") + "')", null);
        }

        if (settingsDialog != null && settingsDialog.isShowing()) {
            applySettingsTheme(settingsDialog, dark);
        }
    }

    private void applySettingsTheme(AlertDialog dialog, boolean dark) {
        int windowBg = dark ? Color.parseColor("#252526") : Color.parseColor("#F3F4F6");
        int text = dark ? Color.WHITE : Color.parseColor("#333333");
        int inputBg = dark ? Color.parseColor("#1E1E1E") : Color.WHITE;
        int btnBg = dark ? Color.parseColor("#3E3E42") : Color.parseColor("#E5E7EB");

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(windowBg));
        }
        if (settingsRoot == null) return;
        settingsRoot.setBackgroundColor(windowBg);
        pathLabel.setTextColor(text);
        themeLabel.setTextColor(text);
        ((TextView) radioLightView).setTextColor(text);
        ((TextView) radioDarkView).setTextColor(text);
        pathText.setBackgroundColor(inputBg);
        pathText.setTextColor(text);
        btnBrowse.setBackgroundColor(btnBg);
        btnBrowse.setTextColor(text);
        btnCancel.setBackgroundColor(btnBg);
        btnCancel.setTextColor(text);
        // 保存按钮保持蓝色不变
    }

    // ==========================================
    // ★ 搜索与过滤逻辑（对应 C# Search_Click / SearchRecursive / ResetTreeState）
    // ==========================================
    private void doSearch() {
        String keyword = searchBox.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (keyword.isEmpty()) {
            resetTreeState(treeRoot);
            treeAdapter.setTree(treeRoot);
            return;
        }

        boolean found = searchRecursive(treeRoot, keyword, 1, false);
        treeAdapter.setTree(treeRoot);

        if (!found) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.search_not_found_title)
                    .setMessage(getString(R.string.search_not_found, keyword))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
    }

    private void resetTreeState(List<ChartNode> items) {
        for (ChartNode item : items) {
            item.visible = true;
            item.expanded = false;
            if (!item.children.isEmpty()) resetTreeState(item.children);
        }
    }

    private boolean searchRecursive(List<ChartNode> items, String keyword, int depth, boolean parentMatched) {
        boolean foundAnyInCollection = false;
        for (ChartNode item : items) {
            String headerText = item.searchText();
            boolean isMatch = headerText.toUpperCase(Locale.ROOT).contains(keyword) || parentMatched;
            boolean childFound = false;

            if (!item.children.isEmpty()) {
                childFound = searchRecursive(item.children, keyword, depth + 1, isMatch);
            }

            if (isMatch || childFound) {
                item.visible = true;
                item.expanded = (depth <= 2);
                foundAnyInCollection = true;
            } else {
                item.visible = false;
                item.expanded = false;
            }
        }
        return foundAnyInCollection;
    }

    // ==========================================
    // ★ 树状目录加载
    // ==========================================
    private void rebuildTree() {
        treeProgress.setVisibility(View.VISIBLE);
        emptyHint.setVisibility(View.GONE);
        final Uri uri = Uri.parse(treeUriStr);
        exec.execute(() -> {
            List<ChartNode> result;
            try {
                result = new ChartTreeBuilder(MainActivity.this).buildTree(uri);
            } catch (Exception e) {
                result = null;
            }
            final List<ChartNode> res = result;
            runOnUiThread(() -> {
                treeProgress.setVisibility(View.GONE);
                if (res == null) {
                    treeRoot = new ArrayList<>();
                    treeAdapter.setTree(treeRoot);
                    emptyHint.setText(R.string.tree_build_failed);
                    emptyHint.setVisibility(View.VISIBLE);
                    Toast.makeText(this, R.string.tree_build_failed, Toast.LENGTH_SHORT).show();
                } else {
                    treeRoot = res;
                    treeAdapter.setTree(treeRoot);
                    if (treeRoot.isEmpty()) {
                        emptyHint.setText(R.string.empty_hint);
                        emptyHint.setVisibility(View.VISIBLE);
                    } else {
                        emptyHint.setVisibility(View.GONE);
                    }
                }
            });
        });
    }

    private void onNodeClicked(ChartNode node) {
        if (node.isFolder) {
            node.expanded = !node.expanded;
            treeAdapter.setTree(treeRoot);
        } else if (node.docUri != null) {
            treeAdapter.setSelected(node);
            openPdf(node);
        }
    }

    // ==========================================
    // ★ PDF 阅读（pdf.js via WebView，自定义 appchart:// scheme）
    // ==========================================
    @SuppressLint("SetJavaScriptEnabled")
    private void initWebView() {
        android.webkit.WebSettings s = pdfWebView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);
        s.setCacheMode(android.webkit.WebSettings.LOAD_DEFAULT);

        pdfWebView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return handleAppChartScheme(request.getUrl());
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
                return handleAppChartScheme(Uri.parse(url));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pdfProgress.setVisibility(View.GONE);
            }
        });

        pdfWebView.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void onViewerStatus(String msg) {
                // 仅用于日志/错误提示，避免误报
                if (msg != null && msg.startsWith("error:")) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show());
                }
            }
        }, "AndroidBridge");

        // 初始占位页（与主题背景一致，避免白闪）
        String placeholder = "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>html,body{margin:0;height:100%;background:"
                + (isDarkMode ? "#1E1E1E" : "#F3F4F6") + ";}</style></head><body></body></html>";
        pdfWebView.loadDataWithBaseURL("https://" + HOST + ".invalid/", placeholder, "text/html", "utf-8", null);
    }

    @Nullable
    private WebResourceResponse handleAppChartScheme(Uri url) {
        if (url == null || !SCHEME.equals(url.getScheme()) || !HOST.equals(url.getHost())) {
            return null;
        }
        String path = url.getPath() == null ? "" : url.getPath();
        String mime;
        String assetPath = null;
        File file = null;

        if ("/viewer.html".equals(path)) {
            assetPath = "pdfjs/viewer.html";
            mime = "text/html";
        } else if ("/pdf.min.js".equals(path)) {
            assetPath = "pdfjs/pdf.min.js";
            mime = "application/javascript";
        } else if ("/pdf.worker.min.js".equals(path)) {
            assetPath = "pdfjs/pdf.worker.min.js";
            mime = "application/javascript";
        } else if (path.startsWith("/pdf/")) {
            String name = path.substring(5);
            if (name.contains("..") || name.contains("/")) return notFound(mimeOf(path));
            file = new File(getCacheDir(), "pdfs/" + name);
            mime = "application/pdf";
            if (!file.exists()) return notFound(mime);
        } else {
            return notFound("text/plain");
        }

        try {
            InputStream is;
            if (assetPath != null) {
                is = getAssets().open(assetPath);
            } else {
                is = new FileInputStream(file);
            }
            return new WebResourceResponse(mime, "utf-8", is);
        } catch (IOException e) {
            return notFound(mime);
        }
    }

    private String mimeOf(String path) {
        if (path.endsWith(".js")) return "application/javascript";
        if (path.endsWith(".pdf")) return "application/pdf";
        return "text/plain";
    }

    private WebResourceResponse notFound(String mime) {
        try {
            return new WebResourceResponse(mime, "utf-8", 404, "Not Found",
                    java.util.Collections.emptyMap(), new InputStream() {
                        @Override
                        public int read() {
                            return -1;
                        }
                    });
        } catch (Exception e) {
            return null;
        }
    }

    private void openPdf(ChartNode node) {
        pdfProgress.setVisibility(View.VISIBLE);
        exec.execute(() -> {
            String cacheName = null;
            try {
                File dir = new File(getCacheDir(), "pdfs");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                cacheName = UUID.randomUUID().toString() + ".pdf";
                try (InputStream in = getContentResolver().openInputStream(node.docUri);
                     OutputStream out = new FileOutputStream(new File(dir, cacheName))) {
                    if (in == null) throw new IOException("null stream");
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                cleanupOldPdfs(dir);
            } catch (Exception e) {
                cacheName = null;
            }
            final String cn = cacheName;
            runOnUiThread(() -> {
                if (cn == null) {
                    pdfProgress.setVisibility(View.GONE);
                    Toast.makeText(this, R.string.pdf_open_failed, Toast.LENGTH_SHORT).show();
                    return;
                }
                currentPdfCacheName = cn;
                pdfWebView.loadUrl("appchart://local/viewer.html?src=" + cn
                        + "&theme=" + (isDarkMode ? "dark" : "light"));
            });
        });
    }

    private void cleanupOldPdfs(File dir) {
        File[] files = dir.listFiles();
        if (files == null || files.length <= MAX_CACHED_PDFS) return;
        Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < files.length - MAX_CACHED_PDFS; i++) {
            // 不删除当前正在显示的
            if (files[i].getName().equals(currentPdfCacheName)) continue;
            //noinspection ResultOfMethodCallIgnored
            files[i].delete();
        }
    }

    @Override
    protected void onDestroy() {
        exec.shutdownNow();
        if (pdfWebView != null) {
            pdfWebView.destroy();
        }
        super.onDestroy();
    }
}