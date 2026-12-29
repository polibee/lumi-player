package dev.anilbeesetti.nextplayer.core.media.cast

/** Renders a minimalist Apple HIG light-themed HTML5 player page for PC / Browser casting. */
object WebCastPageRenderer {

    fun render(title: String, streamUrl: String): String {
        val safeTitle = escapeHtml(title.ifBlank { "Next Player Cast" })
        val safeStreamUrl = escapeHtml(streamUrl)
        val safeJsStreamUrl = escapeJsString(streamUrl)

        return """
            <!DOCTYPE html>
            <html lang="zh-CN">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$safeTitle — Next Player Cast</title>
              <style>
                :root {
                  --bg: #F2F2F7;
                  --surface: #FFFFFF;
                  --muted: #E5E5EA;
                  --label: #000000;
                  --secondary: rgba(60, 60, 67, 0.65);
                  --blue: #007AFF;
                  --blue-tint: rgba(0, 122, 255, 0.10);
                  --green: #248A3D;
                  --green-tint: rgba(52, 199, 89, 0.12);
                }
                * { box-sizing: border-box; }
                body {
                  margin: 0;
                  padding: 24px 16px 40px;
                  background: var(--bg);
                  color: var(--label);
                  font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", "Segoe UI", Roboto, sans-serif;
                }
                .container { max-width: 960px; margin: 0 auto; display: flex; flex-direction: column; gap: 16px; }
                .card {
                  background: var(--surface);
                  border-radius: 18px;
                  padding: 18px;
                  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.04);
                }
                .header { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
                h1 { font-size: 20px; margin: 0; font-weight: 700; word-break: break-word; }
                .badge {
                  display: inline-flex; align-items: center; gap: 6px;
                  background: var(--green-tint); color: var(--green);
                  padding: 4px 10px; border-radius: 999px; font-size: 12px; font-weight: 600;
                }
                .dot { width: 6px; height: 6px; border-radius: 50%; background: var(--green); }
                video {
                  width: 100%; max-height: 70vh; border-radius: 14px;
                  background: #000; display: block; outline: none;
                }
                .actions { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 14px; }
                .btn {
                  border: none; border-radius: 12px; padding: 10px 16px;
                  font-size: 14px; font-weight: 600; cursor: pointer; text-decoration: none;
                  display: inline-flex; align-items: center; gap: 6px;
                }
                .btn-primary { background: var(--blue); color: #FFF; }
                .btn-neutral { background: var(--muted); color: var(--label); }
                .hint { font-size: 13px; color: var(--secondary); margin: 12px 0 0; line-height: 1.5; }
                .url-box {
                  margin-top: 10px; padding: 10px 12px; border-radius: 10px;
                  background: var(--bg); font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
                  font-size: 12px; color: var(--secondary); word-break: break-all;
                }
              </style>
            </head>
            <body>
              <div class="container">
                <div class="card header">
                  <h1>$safeTitle</h1>
                  <span class="badge"><span class="dot"></span>Next Player LAN Cast</span>
                </div>
                <div class="card">
                  <video id="player" controls autoplay playsinline preload="metadata" src="$safeStreamUrl"></video>
                  <div class="actions">
                    <button class="btn btn-primary" onclick="copyStream()">复制视频直链</button>
                    <a class="btn btn-neutral" href="potplayer://$safeStreamUrl">用 PotPlayer 打开</a>
                    <a class="btn btn-neutral" href="vlc://$safeStreamUrl">用 VLC 打开</a>
                  </div>
                  <p class="hint">
                    提示：浏览器原生对 MP4 (H.264/AAC) 兼容性最佳；若遇到 MKV / H.265 / DTS 无声或无法播放，请点击上方按钮使用 PotPlayer / VLC 或复制直链在 mpv 中打开。
                  </p>
                  <div class="url-box" id="streamUrl">$safeStreamUrl</div>
                </div>
              </div>
              <script>
                const STREAM_URL = "$safeJsStreamUrl";
                async function copyStream() {
                  try {
                    await navigator.clipboard.writeText(STREAM_URL);
                    alert("已复制视频直链");
                  } catch (e) {
                    prompt("请手动复制视频直链：", STREAM_URL);
                  }
                }
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun escapeHtml(input: String): String = input
        .replace(
            "&",
            "&amp;",
        )
        .replace(
            "<",
            "&lt;",
        )
        .replace(
            ">",
            "&gt;",
        )
        .replace(
            "\"",
            "&quot;",
        )
        .replace(
            "'",
            "&#39;",
        )

    private fun escapeJsString(input: String): String = input
        .replace(
            "\\",
            "\\\\",
        )
        .replace(
            "\"",
            "\\\"",
        )
        .replace(
            "\n",
            "\\n",
        )
        .replace(
            "\r",
            "",
        )
}
