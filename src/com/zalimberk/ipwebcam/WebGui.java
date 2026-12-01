package com.zalimberk.ipwebcam;

/** Builds the browser GUI page served at /. Pure Java, no Android imports. */
public final class WebGui {

    private WebGui() {
    }

    public static String renderPage() {
        return PAGE;
    }

    private static final String PAGE = "<!DOCTYPE html>\n"
        + "<html lang=\"en\"><head><meta charset=\"utf-8\">\n"
        + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
        + "<title>IP Webcam</title>\n"
        + "<style>\n"
        + "body{background:#101418;color:#e8eef4;font-family:system-ui,Segoe UI,Roboto,sans-serif;margin:0;padding:16px;}\n"
        + "h1{font-size:20px;margin:0 0 4px;}\n"
        + ".sub{color:#8fa3b8;font-size:13px;margin-bottom:12px;}\n"
        + "#status{font-size:13px;color:#9fd18b;background:#1b2530;border:1px solid #2c3a48;border-radius:8px;padding:10px 12px;margin-bottom:12px;white-space:pre-wrap;}\n"
        + "#view{width:100%;max-width:960px;background:#000;border-radius:8px;display:block;min-height:120px;}\n"
        + ".links{margin-top:12px;font-size:14px;line-height:1.9;}\n"
        + ".links a{color:#6db3f2;}\n"
        + "code{background:#1b2530;padding:1px 5px;border-radius:4px;font-size:12px;}\n"
        + ".note{color:#8fa3b8;font-size:12px;margin-top:10px;}\n"
        + "</style></head><body>\n"
        + "<h1>&#128247; IP Webcam</h1>\n"
        + "<div class=\"sub\" id=\"url\"></div>\n"
        + "<div id=\"status\">connecting...</div>\n"
        + "<img id=\"view\" alt=\"live preview\">\n"
        + "<div class=\"links\">\n"
        + "&#128247; <a href=\"/shot.jpg\">Snapshot (shot.jpg)</a><br>\n"
        + "&#127916; MJPEG stream: <a href=\"/video\"><code>/video</code></a> (multipart/x-mixed-replace)<br>\n"
        + "&#127916; H.264 stream: <a href=\"/stream.ts\"><code>/stream.ts</code></a> (MPEG-TS)<br>\n"
        + "&#128200; <a href=\"/status.json\"><code>/status.json</code></a>\n"
        + "</div>\n"
        + "<div class=\"note\">OBS Studio: add a <b>Browser</b> source pointing at this page, or a media source using the raw stream URLs above. "
        + "On Linux: <code>vlc http://&lt;phone-ip&gt;:8080/video</code> or <code>mpv http://&lt;phone-ip&gt;:8080/stream.ts</code>. "
        + "Change codec / resolution / fps / zoom / mirror in the phone app.</div>\n"
        + "<script>\n"
        + "var img=document.getElementById('view');\n"
        + "var mjpeg=true;\n"
        + "function preview(){ if(mjpeg){ img.onerror=function(){setTimeout(function(){img.src='/video?ts='+Date.now();},1000);}; img.src='/video?ts='+Date.now(); } else { img.onerror=function(){setTimeout(preview,1000);}; img.src='/shot.jpg?ts='+Date.now(); setTimeout(preview,500); } }\n"
        + "function refresh(){ fetch('/status.json').then(function(r){return r.json();}).then(function(s){\n"
        + " document.getElementById('url').textContent=s.running?('Streaming at '+s.urls.index):('not running'+(s.error?' ('+s.error+')':''));\n"
        + " document.getElementById('status').textContent = s.running ? ('codec: '+s.codec+'\\nresolution: '+s.resolution+' @ '+s.fps+' fps (actual '+s.fpsActual+')'+'\\nquality: '+(s.codec==='mjpeg'?('jpeg q'+s.jpegQuality):('bitrate '+(s.bitrate/1000)+' kbps'))+'   zoom: '+s.zoom+'/'+s.maxZoom+'   mirror: '+s.mirror+'   rotation: '+s.rotation+'\\u00b0'+'\\nstream clients: '+s.streamClients+'   facing: '+s.facing) : 'start streaming from the phone app';\n"
        + " var wasMjpeg=mjpeg; mjpeg=(s.codec==='mjpeg'); if(wasMjpeg!==mjpeg){preview();}\n"
        + "}).catch(function(){ document.getElementById('status').textContent='cannot reach /status.json'; }); }\n"
        + "preview(); setInterval(refresh,2000); refresh();\n"
        + "</script></body></html>\n";
}
