/*
 * Copyright 2024 Readium Foundation. All rights reserved.
 * Use of this source code is governed by the BSD-style license
 * available in the top-level LICENSE file of the project.
 */

package org.readium.navigator.web.internals.webapi

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.readium.r2.shared.util.AbsoluteUrl
import timber.log.Timber

public class DelegatingGesturesListener(
    private val onTapDelegate: (DpOffset) -> Unit,
    private val onLinkActivatedDelegate: (AbsoluteUrl, String) -> Unit,
    private val onDecorationActivatedDelegate: (String, String, DpRect, DpOffset) -> Unit,
) : GesturesListener {

    override fun onTap(offset: DpOffset) {
        onTapDelegate(offset)
    }

    override fun onLinkActivated(
        href: AbsoluteUrl,
        outerHtml: String,
    ) {
        onLinkActivatedDelegate(href, outerHtml)
    }

    override fun onDecorationActivated(
        id: String,
        group: String,
        rect: DpRect,
        offset: DpOffset,
    ) {
        onDecorationActivatedDelegate(id, group, rect, offset)
    }
}

public interface GesturesListener {

    public fun onTap(offset: DpOffset)

    public fun onLinkActivated(href: AbsoluteUrl, outerHtml: String)

    public fun onDecorationActivated(id: String, group: String, rect: DpRect, offset: DpOffset)
}

public class GesturesApi(
    private val webView: WebView,
    public var listener: GesturesListener? = null,
) {
    private val coroutineScope: CoroutineScope =
        MainScope()

    init {
        webView.addJavascriptInterface(this, "gestures")
    }

    @android.webkit.JavascriptInterface
    public fun onTap(eventJson: String) {
        coroutineScope.launch {
            val tapEvent = Json.decodeFromString<JsonOffset>(eventJson)
            listener?.onTap(DpOffset(tapEvent.x.dp, tapEvent.y.dp))
        }
    }

    @android.webkit.JavascriptInterface
    public fun onLinkActivated(href: String, outerHtml: String) {
        coroutineScope.launch {
            val url = AbsoluteUrl(href)
            if (url == null) {
                // A tel:, mailto: or sms: link is not hierarchical: AbsoluteUrl refuses it, so it is opened here
                // (the click was already prevented by the script of the page).
                openOpaqueLink(href)
                return@launch
            }
            listener?.onLinkActivated(url, outerHtml)
        }
    }

    private fun openOpaqueLink(href: String) {
        val uri = Uri.parse(href.trim())
        val intent = when (uri.scheme?.lowercase()) {
            // The dialer opens with the number typed, without calling: no permission needed.
            "tel" -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + telNumber(uri.schemeSpecificPart.orEmpty())))
            "mailto" -> Intent(Intent.ACTION_SENDTO, uri)
            "sms", "smsto" -> Intent(Intent.ACTION_SENDTO, uri)
            else -> return
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            webView.context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Timber.w(e, "No app to open $href")
        }
    }

    /** Keeps the leading + and the digits only: "(053) 123-4567" gives "0531234567". */
    private fun telNumber(number: String): String {
        val trimmed = number.substringBefore(';').trim()
        val digits = trimmed.filter { it.isDigit() }
        return if (trimmed.startsWith("+")) "+$digits" else digits
    }

    @android.webkit.JavascriptInterface
    public fun onDecorationActivated(id: String, group: String, rect: String, offset: String) {
        coroutineScope.launch {
            val jsonRect = Json.decodeFromString<JsonRect>(rect)
            val jsonOffset = Json.decodeFromString<JsonOffset>(offset)
            Timber.d("onDecorationActivated offset ${jsonOffset.x} ${jsonOffset.y}")
            Timber.d("onDecorationActivated rect ${jsonRect.left} ${jsonRect.top}")
            listener?.onDecorationActivated(
                id = id,
                group = group,
                rect = DpRect(
                    left = jsonRect.left.dp,
                    top = jsonRect.top.dp,
                    right = jsonRect.right.dp,
                    bottom = jsonRect.bottom.dp
                ),
                offset = DpOffset(jsonOffset.x.dp, jsonOffset.y.dp)
            )
        }
    }
}
