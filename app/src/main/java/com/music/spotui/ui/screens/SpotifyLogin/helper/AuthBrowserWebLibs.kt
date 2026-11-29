package com.music.spotui.ui.screens.SpotifyLogin.helper

import android.webkit.JavascriptInterface
import com.music.spotui.ui.screens.SpotifyLogin.module.AuthWebStudioEngine
import org.json.JSONObject

/**
 * In-page web runtime helpers for the SpotUI Auth Browser Engine & Web Studio:
 * - SecureNativeBridge (`window.SecureNativeBridge`)
 * - DomReady (`window.DomReady`)
 * - MRAIDAnalytics / PerformanceMonitor / AccessibilityManager (`window.SpotuiWebRuntime`)
 *
 * Strictly read-only DOM/telemetry helpers: never overrides `navigator` properties,
 * `Object.defineProperty`, or browser globals that could trigger bot/reCAPTCHA blocks.
 */
internal object AuthBrowserWebLibs {

    const val JS_BRIDGE_NAME = "SpotuiNativeBridge"

    class NativeJsBridge(
        private val onJsCommand: ((String) -> Unit)? = null,
    ) {
        @JavascriptInterface
        fun onEvent(jsonPayload: String) {
            runCatching {
                val obj = JSONObject(jsonPayload)
                val type = obj.optString("type", "event")
                val detail = obj.optString("detail", jsonPayload)
                when (type) {
                    "dom_ready" -> AuthWebStudioEngine.appendConsole("[DomReady] $detail")
                    "perf" -> AuthWebStudioEngine.recordPageTiming(
                        url = obj.optString("url"),
                        loadMs = obj.optLong("loadMs", 0L),
                    )
                    "stream_detected" -> AuthWebStudioEngine.recordStreamCandidate(
                        url = obj.optString("streamUrl"),
                        mimeType = obj.optString("mime", "media"),
                        title = obj.optString("title", "Detected Media Stream"),
                    )
                    "bridge_call" -> {
                        val method = obj.optString("method")
                        AuthWebStudioEngine.appendConsole("[SecureNativeBridge] call=$method")
                        onJsCommand?.invoke(method)
                    }
                    "a11y" -> AuthWebStudioEngine.appendConsole("[A11y] $detail")
                    else -> AuthWebStudioEngine.appendConsole("[$type] $detail")
                }
            }
        }
    }

    /**
     * Safe page script injected on page finish. Skips sensitive auth verification paths
     * when minimal mode is desired, and always leaves navigator/prototypes untouched.
     */
    fun buildSafeRuntimeScript(): String = """
        (function() {
          try {
            if (window.__spotuiRuntimeInstalled) return;
            window.__spotuiRuntimeInstalled = true;

            var bridge = window.$JS_BRIDGE_NAME;
            function emit(type, payload) {
              try {
                if (bridge && typeof bridge.onEvent === 'function') {
                  bridge.onEvent(JSON.stringify(Object.assign({ type: type, url: location.href }, payload || {})));
                }
              } catch (e) {}
            }

            // 1. DomReady library
            var DomReady = (function() {
              var readyList = [];
              var fired = (document.readyState === 'complete' || document.readyState === 'interactive');
              function flush() {
                if (fired) return;
                fired = true;
                while (readyList.length > 0) {
                  var fn = readyList.shift();
                  try { fn(); } catch (e) {}
                }
              }
              if (!fired) {
                document.addEventListener('DOMContentLoaded', flush, { once: true });
                window.addEventListener('load', flush, { once: true });
              }
              return {
                isReady: function() { return fired; },
                ready: function(fn) {
                  if (typeof fn !== 'function') return;
                  if (fired) { try { fn(); } catch (e) {} } else { readyList.push(fn); }
                }
              };
            })();
            window.DomReady = window.DomReady || DomReady;

            // 2. SecureNativeBridge (SDK Bridge v4.0)
            if (!window.SecureNativeBridge) {
              window.SecureNativeBridge = {
                sdkVersion: '4.0',
                requestCounter: 0,
                call: function(method, args) {
                  var id = ++this.requestCounter;
                  emit('bridge_call', { id: id, method: String(method || ''), args: args || {} });
                  return id;
                }
              };
            }

            // 3. MRAIDAnalytics + PerformanceMonitor + AccessibilityManager + Stream Sniffer
            window.SpotuiWebRuntime = {
              scanStreams: function() {
                var urls = [];
                document.querySelectorAll('video, audio, source').forEach(function(el) {
                  var src = el.currentSrc || el.src || el.getAttribute('src');
                  if (src && (src.indexOf('http') === 0 || src.indexOf('blob:') === 0)) {
                    urls.push(src);
                    emit('stream_detected', {
                      streamUrl: src,
                      mime: el.tagName.toLowerCase(),
                      title: document.title || location.hostname
                    });
                  }
                });
                return urls.length;
              },
              auditA11y: function() {
                var imgs = document.querySelectorAll('img:not([alt])').length;
                var inputs = document.querySelectorAll('input:not([aria-label]):not([id])').length;
                emit('a11y', { detail: 'missingAlt=' + imgs + ', unlabeledInputs=' + inputs });
                return { missingAlt: imgs, unlabeledInputs: inputs };
              }
            };

            DomReady.ready(function() {
              var navEntry = (performance && performance.getEntriesByType) ? performance.getEntriesByType('navigation')[0] : null;
              var loadMs = navEntry && navEntry.domContentLoadedEventEnd ? Math.round(navEntry.domContentLoadedEventEnd) : 0;
              emit('dom_ready', { detail: document.title || location.hostname });
              emit('perf', { loadMs: loadMs });
              window.SpotuiWebRuntime.scanStreams();
            });
          } catch (err) {}
        })();
    """.trimIndent()
}
