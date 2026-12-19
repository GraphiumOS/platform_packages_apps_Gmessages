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

package com.graphium.messages.receiver

/**
 * Finds a verification code (one-time password) in a message, on the device. A message counts
 * when it mentions a code, OTP, PIN, passcode or verification and holds a 4 to 8 digit number
 * that is not part of a longer number (such as an amount, a date or a phone number).
 */
object OtpDetector {
    private val KEYWORDS = Regex(
        "(?i)\\b(otp|one[- ]time|code|passcode|pin|verif\\w*|password|2fa|token|auth\\w*)\\b|कोड|ओटीपी"
    )

    // 4 to 8 digits, optionally split once by a space or dash (123-456), with no digit, comma
    // or dot next to them, so 1,250.00 or 98765 43210 do not count; "G-835247" does.
    private val CODE = Regex("(?<![\\d.,/:])(?<!\\d-)(\\d{3,4}[- ]\\d{3,4}|\\d{4,8})(?![\\d.,/:-]?\\d)")

    /** The code in [body] without separators, or null if the message is not a code message. */
    fun find(body: String): String? = findMatch(body)?.first

    /**
     * The code (without separators) and where it is written in [body], or null if the message
     * is not a code message.
     */
    fun findMatch(body: String): Pair<String, IntRange>? {
        if (!KEYWORDS.containsMatchIn(body)) return null
        // Prefer the number closest after a keyword, as in "Your code is 123456".
        val keyword = KEYWORDS.find(body)!!.range.first
        return CODE.findAll(body)
            .map { it.range to it.value.filter(Char::isDigit) }
            .filter { it.second.length in 4..8 }
            .minByOrNull { (range, _) ->
                val start = range.first
                if (start >= keyword) start - keyword else 10_000 + keyword - start
            }
            ?.let { (range, code) -> code to range }
    }
}
