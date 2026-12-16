/* 航图阅读器 pdf.js 查看器（适配 pdf.js 1.10 API，兼容旧版 WebView） */
(function () {
    'use strict';

    var statusEl = document.getElementById('status');
    var pagesEl = document.getElementById('pages');
    var wrapEl = document.getElementById('zoomwrap');

    function getParam(name) {
        var q = location.search.substring(1);
        var pairs = q.split('&');
        for (var i = 0; i < pairs.length; i++) {
            var kv = pairs[i].split('=');
            if (decodeURIComponent(kv[0]) === name) return decodeURIComponent(kv[1] || '');
        }
        return '';
    }

    function notify(msg) {
        try { window.AndroidBridge.onViewerStatus(msg); } catch (e) { /* ignore */ }
    }

    var srcId = getParam('src');
    var theme = getParam('theme') || 'light';
    document.body.className = theme;

    // 供原生端实时切换主题
    window.setTheme = function (t) {
        document.body.className = (t === 'dark') ? 'dark' : 'light';
    };

    if (!window.pdfjsLib) {
        statusEl.textContent = 'pdf.js 加载失败';
        notify('error:pdf.js 加载失败');
        return;
    }
    pdfjsLib.GlobalWorkerOptions.workerSrc = 'pdf.worker.min.js';

    if (!srcId) {
        statusEl.textContent = '未选择航图';
        return;
    }

    var dpr = Math.min(window.devicePixelRatio || 1, 2);
    var pdfDoc = null;
    var pageCanvases = [];
    var zoom = 1;

    function fail(msg) {
        statusEl.style.display = '';
        statusEl.textContent = msg;
        notify('error:' + msg);
    }

    function fitWidthScale(page) {
        var w = wrapEl.clientWidth || document.documentElement.clientWidth || window.innerWidth || 320;
        var vp = page.getViewport(1);
        if (!vp || !vp.width) return 1;
        return w / vp.width;
    }

    // 通过 XHR 取回 PDF 字节（appchart://local/pdf/<id> 由原生端拦截）
    var xhr = new XMLHttpRequest();
    xhr.open('GET', 'pdf/' + encodeURIComponent(srcId), true);
    xhr.responseType = 'arraybuffer';
    xhr.onload = function () {
        if ((xhr.status !== 200 && xhr.status !== 0) || !xhr.response) {
            fail('加载失败 (HTTP ' + xhr.status + ')');
            return;
        }
        pdfjsLib.getDocument({ data: new Uint8Array(xhr.response) }).promise.then(function (doc) {
            pdfDoc = doc;
            statusEl.style.display = 'none';
            buildPages();
        }, function (err) {
            fail('无法解析 PDF' + (err && err.message ? ': ' + err.message : ''));
        });
    };
    xhr.onerror = function () { fail('加载失败'); };
    xhr.send();

    function buildPages() {
        pagesEl.innerHTML = '';
        pageCanvases = [];
        var total = pdfDoc.numPages;
        var chain = Promise.resolve();

        for (var n = 1; n <= total; n++) {
            (function (num) {
                chain = chain.then(function () {
                    return pdfDoc.getPage(num);
                }).then(function (page) {
                    var s = fitWidthScale(page);
                    var vp1 = page.getViewport(1);
                    var cssW = Math.ceil(vp1.width * s);
                    var cssH = Math.ceil(vp1.height * s);
                    var canvas = document.createElement('canvas');
                    canvas.setAttribute('width', String(Math.ceil(cssW * dpr)));
                    canvas.setAttribute('height', String(Math.ceil(cssH * dpr)));
                    canvas.style.width = cssW + 'px';
                    canvas.style.height = cssH + 'px';
                    pagesEl.appendChild(canvas);
                    pageCanvases.push({ canvas: canvas, page: page, scale: s, rendered: false, rendering: false });
                    if (num === total) scheduleRender();
                }).catch(function () {
                    // 单页失败不中断整本
                });
            })(n);
        }
    }

    var lastSchedule = 0;
    function scheduleRender() {
        var now = Date.now();
        if (now - lastSchedule < 120) return;
        lastSchedule = now;
        var vh = window.innerHeight || document.documentElement.clientHeight;
        for (var i = 0; i < pageCanvases.length; i++) {
            var pc = pageCanvases[i];
            if (pc.rendered || pc.rendering) continue;
            var rect = pc.canvas.getBoundingClientRect();
            if (rect.bottom > -1000 && rect.top < vh + 1000) {
                renderPage(pc);
            }
        }
    }

    function renderPage(pc) {
        pc.rendering = true;
        try {
            var ctx = pc.canvas.getContext('2d');
            var viewport = pc.page.getViewport(pc.scale * dpr);
            pc.page.render({ canvasContext: ctx, viewport: viewport }).promise.then(function () {
                pc.rendering = false;
                pc.rendered = true;
            }, function () {
                pc.rendering = false;
            });
        } catch (e) {
            pc.rendering = false;
        }
    }

    window.addEventListener('scroll', scheduleRender, false);
    window.addEventListener('resize', function () {
        lastSchedule = 0;
        scheduleRender();
    }, false);

    // 双指缩放（CSS transform），双击复位
    var pinchActive = false;
    var startDist = 0;
    var startZoom = 1;
    var lastTapTime = 0;

    function touchDist(touches) {
        var dx = touches[0].pageX - touches[1].pageX;
        var dy = touches[0].pageY - touches[1].pageY;
        return Math.sqrt(dx * dx + dy * dy) || 1;
    }

    document.addEventListener('touchstart', function (e) {
        if (e.touches.length === 2) {
            pinchActive = true;
            startDist = touchDist(e.touches);
            startZoom = zoom;
        }
    }, false);

    document.addEventListener('touchmove', function (e) {
        if (pinchActive && e.touches.length === 2) {
            var d = touchDist(e.touches);
            var z = startZoom * d / startDist;
            z = Math.max(1, Math.min(5, z));
            zoom = z;
            wrapEl.style.transform = 'scale(' + z + ')';
            if (e.preventDefault) e.preventDefault();
        }
    }, false);

    document.addEventListener('touchend', function (e) {
        if (e.touches.length < 2) pinchActive = false;
        if (e.touches.length === 0) {
            var now = Date.now();
            if (now - lastTapTime < 300) {
                zoom = 1;
                wrapEl.style.transform = '';
            }
            lastTapTime = now;
        }
    }, false);
})();