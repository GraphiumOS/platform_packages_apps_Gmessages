/*
 * Copyright (C) 2026 GraphiumOS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.graphium.messages.ui.components

import android.util.Patterns
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.graphium.messages.receiver.OtpDetector

/** What a tappable part of a message is: each type has its own menu. */
enum class MessageLinkType { URL, EMAIL, PHONE, OTP }

/** A tappable part of a message: [start] until [end] of the text, and what it stands for. */
data class MessageLink(
    val type: MessageLinkType,
    val start: Int,
    val end: Int,
    /** The text as written. */
    val text: String,
    /** What to act on: the code without separators, the number or address without spaces. */
    val value: String,
)

object MessageLinks {
    private const val MIN_PHONE_DIGITS = 7
    private const val MAX_PHONE_DIGITS = 15

    // A number as people write it: +91 98765 43210, (022) 1234-5678, 98765-43210. Not part of a
    // longer run of digits or letters.
    private val PHONE = Regex("(?<![\\w@.+])(\\+?\\d[\\d\\s().-]{5,18}\\d)(?![\\w@])")

    /**
     * The codes, e-mail addresses, web links and phone numbers in [body], in order. Where two
     * overlap, the first of code, address, link, number wins: a number inside a web address is
     * part of the address, a code is not a phone number.
     */
    fun find(body: String, detectCode: Boolean): List<MessageLink> {
        val found = ArrayList<MessageLink>()

        fun add(type: MessageLinkType, range: IntRange, value: String? = null) {
            val start = range.first
            val end = range.last + 1
            if (found.any { start < it.end && end > it.start }) return
            val text = body.substring(start, end)
            found.add(MessageLink(type, start, end, text, value ?: text))
        }

        if (detectCode) {
            OtpDetector.findMatch(body)?.let { (code, range) -> add(MessageLinkType.OTP, range, code) }
        }
        Patterns.EMAIL_ADDRESS.toRegex().findAll(body).forEach { add(MessageLinkType.EMAIL, it.range) }
        Patterns.WEB_URL.toRegex().findAll(body).forEach {
            // Trailing punctuation belongs to the sentence, not to the link.
            val trimmed = it.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'')
            if (trimmed.isNotEmpty()) add(MessageLinkType.URL, it.range.first until it.range.first + trimmed.length)
        }
        PHONE.findAll(body).forEach {
            val digits = it.value.count(Char::isDigit)
            if (digits in MIN_PHONE_DIGITS..MAX_PHONE_DIGITS) {
                val value = it.value.filter { c -> c.isDigit() || c == '+' }
                add(MessageLinkType.PHONE, it.range, value)
            }
        }
        return found.sortedBy { it.start }
    }

    /**
     * [body] with each link set apart as a small tinted chip of its own, in [chip] behind the
     * text, so it reads as a separate thing and shows that it can be tapped.
     */
    fun annotate(body: String, links: List<MessageLink>, chip: Color): AnnotatedString =
        buildAnnotatedString {
            var at = 0
            for (link in links) {
                if (link.start > at) append(body.substring(at, link.start))
                val style = SpanStyle(
                    background = chip,
                    fontWeight = FontWeight.SemiBold,
                )
                pushStyle(style)
                append(link.text)
                pop()
                at = link.end
            }
            if (at < body.length) append(body.substring(at))
        }

    /** A link written without "https://" (www.example.com) still has to open. */
    fun openableUrl(url: String): String =
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(url)) url else "https://$url"
}
