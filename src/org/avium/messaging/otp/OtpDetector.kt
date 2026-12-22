package org.avium.messaging.otp

/**
 * Bilingual (English + Chinese) SMS OTP verification code detector designed for
 * high precision and zero false positives on prices, dates, phone hotlines, or card tails.
 */
object OtpDetector {

    data class OtpResult(
        val code: String,
        val senderHint: String?,
    )

    private val URL_REGEX = Regex("""(?i)(?:[a-z][a-z0-9+.-]*://\S+|www\.\S+)""")

    private val SIGNATURE_REGEX = Regex("""(?:【([^】]{1,24})】|\[([^\]]{1,24})\])""")

    private val CHINESE_KEYWORDS = listOf(
        "验证码",
        "校验码",
        "动态码",
        "确认码",
        "安全码",
        "动态密码",
        "一次性密码",
        "临时密码",
        "验证代码",
        "校验代码",
        "安全代码",
        "登录码",
        "取件码",
        "身份码",
        "授权码",
        "口令",
        "认证码",
        "短信码",
        "随机码",
        "驗證碼",
        "校驗碼",
        "動態碼",
        "確認碼",
        "安全碼",
        "動態密碼",
        "一次性密碼",
        "臨時密碼",
        "驗證代碼",
        "登入碼",
        "取件碼",
        "授權碼",
        "認證碼",
    )

    private val PICKUP_KEYWORDS = listOf(
        "取件码",
        "取件碼",
        "提货码",
        "提貨碼",
        "取货码",
        "取貨碼",
        "自提码",
        "自提碼",
    )

    // Strict ASCII word boundaries prevent "pin" matching "shipping" or "code" matching "decode"
    private val ENGLISH_KEYWORD_REGEX = Regex(
        """(?i)(?<![a-zA-Z])(?:verification|verify|passcode|one[- ]?time|otp|auth(?:entication)?|security\s+(?:code|pin)|login\s+(?:code|pin)|access\s+(?:code|pin)|confirm(?:ation)?\s+code|sms\s+(?:code|pin)|temp(?:orary)?\s+(?:code|pin)|pin|code)(?![a-zA-Z])"""
    )

    // Non-OTP modifiers preceding bare English "code" or "pin" (e.g. Promo code, Order code, Zip code)
    private val NON_OTP_ENGLISH_CODE_PREFIX_REGEX = Regex(
        """(?i)(?:promo(?:tion(?:al)?)?|coupon|discount|voucher|gift|order|zip|postal|post|area|country|dial(?:ing)?|error|status|http|exit|bar|qr|source|tracking|invite|invitation|referral|redeem|redemption|product|item|sku|model|colou?r|dress|branch|routing|swift|iban|sort|tax|flight|booking|reservation|ticket|seat|gate|room|door|locker|parcel|package|pickup|pick-up|hair|safety|bowling|rolling|push|map|location|drop|lapel|enamel|bobby|clothes|hat|tie|brooch|collar)\s+$"""
    )

    private val NON_OTP_BEFORE_CANDIDATE_REGEX = Regex(
        """(?i)(?:promo(?:tion(?:al)?)?\s+code|coupon\s+code|discount\s+code|voucher\s+code|gift\s+code|order\s+code|zip\s+code|postal\s+code|area\s+code|error\s+code|status\s+code|tracking\s+code|invite\s+code|referral\s+code|优惠码|折扣码|兑换码|邀请码|邮编|区号|错误码)\s*[:：#]?\s*$"""
    )

    // Matches Chinese parcel pickup codes like 12-3-4567, A-12-3456, 5-2-3018
    private val PICKUP_CODE_REGEX = Regex("""(?<![A-Za-z0-9-])([A-Za-z0-9]{1,3}-\d{1,3}-\d{3,5})(?![A-Za-z0-9-])""")

    // Matches G-123456 / A-482916 style prefixed codes
    private val PREFIXED_CODE_REGEX = Regex("""(?<![A-Za-z0-9])[A-Z]-(\d{4,8})(?![A-Za-z0-9])""")

    // Matches hyphenated 6-digit codes like 123-456 (common from Apple/Discord/Microsoft)
    private val HYPHENATED_SIX_REGEX = Regex("""(?<![A-Za-z0-9-])(\d{3})-(\d{3})(?![A-Za-z0-9-])""")

    // Matches space-separated 6-digit codes like 123 456 (common from Telegram/Apple/PayPal/banks)
    private val SPACED_SIX_REGEX = Regex("""(?<![A-Za-z0-9-])(\d{3}) (\d{3})(?![A-Za-z0-9-])""")

    // Matches standalone 4-8 digit codes (CJK characters are not [A-Za-z0-9], so 【482916】 or 码482916 matches)
    private val DIGIT_CODE_REGEX = Regex("""(?<![A-Za-z0-9])(\d{4,8})(?![A-Za-z0-9])""")

    // Matches 5-8 char uppercase alphanumeric codes only when mixed with digits
    private val ALPHANUM_CODE_REGEX = Regex("""(?<![A-Za-z0-9])([A-Z0-9]{5,8})(?![A-Za-z0-9])""")

    private val CURRENCY_PREFIX_REGEX = Regex("""(?i)(?:¥|￥|\$|€|£|rmb|cny|usd|hk\$|nt\$)\s*$""")
    private val CURRENCY_SUFFIX_REGEX = Regex("""(?i)^\s*(?:元|块|角|分|圆|(?:rmb|cny|usd)(?![a-zA-Z])|\.\d+)""")
    private val DECIMAL_PREFIX_REGEX = Regex("""\d\.$""")
    private val DATE_TIME_SUFFIX_REGEX = Regex("""(?i)^\s*(?:年|月|日|号|號|点|點|时|時|分钟|分鐘|分|秒钟|秒鐘|秒|小时|小時|天|(?:mins?|minutes?|secs?|seconds?|hours?|hrs?|days?)(?![a-zA-Z])|:\d{2}|[-/.]\d{1,2})""")
    private val DATE_TIME_PREFIX_REGEX = Regex("""(?:\d{4}[-/年]|\d{1,2}[-/月:])$""")
    private val YEAR_PREFIX_REGEX = Regex("""(?i)(?:in|year|copyright|©)\s+$""")
    private val PHONE_PREFIX_REGEX = Regex("""(?i)(?:\+\d{0,3}\s*|\d-|\d{3}\s\d{4}\s|tel[:：]?|call\s+|热线[:：]?|客服[:：]?|电话[:：]?|電話[:：]?|致电[:：]?|拨打[:：]?|400[- ]?|800[- ]?)\s*$""")
    private val PHONE_HYPHEN_SUFFIX_REGEX = Regex("""^-\d{3,4}(?!\d)""")
    private val SPACE_PHONE_BEFORE_REGEX = Regex("""(?:^|[^0-9])\d{3}\s$""")
    private val SPACE_PHONE_AFTER_REGEX = Regex("""^\s\d{3,4}(?!\d)""")
    private val TAIL_PREFIX_REGEX = Regex("""(?i)(?:尾号|尾號|卡号|卡號|账号|賬號|账户|賬戶|单号|單號|订单|訂單|运单|運單|ending\s+in|last\s+4|card\s*#?|acct\.?\s*#?|order\s*#?)\s*[:：]?\s*$""")

    private val KNOWN_HOTLINES = setOf(
        "10000", "10010", "10086", "12306", "12315", "12345",
        "95508", "95511", "95518", "95528", "95533", "95555",
        "95566", "95568", "95577", "95588", "95595", "95599",
        "95118", "95188", "95017", "95080", "95338", "95522",
    )

    private data class Span(val start: Int, val end: Int)

    private data class Candidate(
        val code: String,
        val start: Int,
        val end: Int,
        val isPureDigits: Boolean,
        val isPrefixed: Boolean,
        val isPickupCode: Boolean = false,
    )

    fun detect(rawBody: String?): OtpResult? {
        if (rawBody.isNullOrBlank()) return null

        val senderHint = extractSenderHint(rawBody)
        // Strip URLs before scanning so query params or URL paths never trigger false matches
        val sanitized = URL_REGEX.replace(rawBody, " ")

        val keywordSpans = findKeywordSpans(sanitized)
        if (keywordSpans.isEmpty()) return null

        val isPickupMessage = PICKUP_KEYWORDS.any { sanitized.contains(it) }
        val candidates = collectCandidates(sanitized, isPickupMessage)
        if (candidates.isEmpty()) return null

        var bestCandidate: Candidate? = null
        var bestScore = Int.MAX_VALUE

        for (candidate in candidates) {
            if (isFalsePositive(sanitized, candidate)) continue

            val minDistance = minKeywordDistance(candidate, keywordSpans)
            // Alphanumeric codes must be close to a keyword to avoid matching promo IDs
            if (!candidate.isPureDigits && !candidate.isPrefixed && !candidate.isPickupCode && minDistance > 24) continue
            // Reject candidates that are extremely far from any keyword
            if (minDistance > 80) continue

            // Slight preference for pure digits / prefixed codes and codes appearing right after a keyword
            val appearsAfterKeyword = keywordSpans.any { candidate.start >= it.end && (candidate.start - it.end) == minDistance }
            val typePenalty = when {
                candidate.isPickupCode -> 0
                candidate.isPrefixed -> 0
                candidate.isPureDigits -> 0
                else -> 6
            }
            val orderBonus = if (appearsAfterKeyword) 0 else 2
            val lengthBonus = if (candidate.code.length in 4..6) 0 else 1
            val score = minDistance * 4 + typePenalty + orderBonus + lengthBonus

            if (score < bestScore) {
                bestScore = score
                bestCandidate = candidate
            }
        }

        val winner = bestCandidate ?: return null
        return OtpResult(code = winner.code, senderHint = senderHint)
    }

    fun extractCode(rawBody: String?): String? = detect(rawBody)?.code

    private fun extractSenderHint(body: String): String? {
        for (match in SIGNATURE_REGEX.findAll(body)) {
            val hint = (match.groups[1]?.value ?: match.groups[2]?.value)?.trim()
            if (!hint.isNullOrEmpty() && !hint.all { ch -> ch.isDigit() }) {
                return hint
            }
        }
        return null
    }

    private fun findKeywordSpans(text: String): List<Span> {
        val spans = ArrayList<Span>()
        for (kw in CHINESE_KEYWORDS) {
            var idx = text.indexOf(kw)
            while (idx >= 0) {
                spans.add(Span(idx, idx + kw.length))
                idx = text.indexOf(kw, idx + kw.length)
            }
        }
        for (match in ENGLISH_KEYWORD_REGEX.findAll(text)) {
            val word = match.value.lowercase()
            if (word == "code" || word == "pin") {
                val prefixStart = (match.range.first - 24).coerceAtLeast(0)
                val before = text.substring(prefixStart, match.range.first)
                if (NON_OTP_ENGLISH_CODE_PREFIX_REGEX.containsMatchIn(before)) {
                    continue
                }
            }
            spans.add(Span(match.range.first, match.range.last + 1))
        }
        return spans
    }

    private fun collectCandidates(text: String, isPickupMessage: Boolean): List<Candidate> {
        val result = ArrayList<Candidate>()
        val coveredDigitRanges = HashSet<IntRange>()
        val coveredPickupRanges = ArrayList<IntRange>()

        if (isPickupMessage) {
            for (match in PICKUP_CODE_REGEX.findAll(text)) {
                val group = match.groups[1] ?: continue
                coveredPickupRanges.add(group.range)
                result.add(
                    Candidate(
                        code = group.value,
                        start = group.range.first,
                        end = group.range.last + 1,
                        isPureDigits = false,
                        isPrefixed = false,
                        isPickupCode = true,
                    )
                )
            }
        }

        fun overlapsPickup(range: IntRange): Boolean {
            return coveredPickupRanges.any { p -> range.first <= p.last && p.first <= range.last }
        }

        for (match in PREFIXED_CODE_REGEX.findAll(text)) {
            if (overlapsPickup(match.range)) continue
            val digitGroup = match.groups[1] ?: continue
            coveredDigitRanges.add(digitGroup.range)
            result.add(
                Candidate(
                    code = digitGroup.value,
                    start = match.range.first,
                    end = match.range.last + 1,
                    isPureDigits = true,
                    isPrefixed = true,
                )
            )
        }

        for (match in HYPHENATED_SIX_REGEX.findAll(text)) {
            val g1 = match.groups[1] ?: continue
            val g2 = match.groups[2] ?: continue
            result.add(
                Candidate(
                    code = g1.value + g2.value,
                    start = match.range.first,
                    end = match.range.last + 1,
                    isPureDigits = true,
                    isPrefixed = false,
                )
            )
        }

        for (match in SPACED_SIX_REGEX.findAll(text)) {
            val g1 = match.groups[1] ?: continue
            val g2 = match.groups[2] ?: continue
            // Reject 3+3 followed by another 3-4 digits (e.g. "415 555 0199" phone number)
            val tailStart = match.range.last + 1
            val after = text.substring(tailStart, (tailStart + 8).coerceAtMost(text.length))
            if (SPACE_PHONE_AFTER_REGEX.containsMatchIn(after)) continue
            result.add(
                Candidate(
                    code = g1.value + g2.value,
                    start = match.range.first,
                    end = match.range.last + 1,
                    isPureDigits = true,
                    isPrefixed = false,
                )
            )
        }

        for (match in DIGIT_CODE_REGEX.findAll(text)) {
            val group = match.groups[1] ?: continue
            if (group.range in coveredDigitRanges || overlapsPickup(group.range)) continue
            coveredDigitRanges.add(group.range)
            result.add(
                Candidate(
                    code = group.value,
                    start = group.range.first,
                    end = group.range.last + 1,
                    isPureDigits = true,
                    isPrefixed = false,
                )
            )
        }

        for (match in ALPHANUM_CODE_REGEX.findAll(text)) {
            val group = match.groups[1] ?: continue
            if (group.range in coveredDigitRanges || overlapsPickup(group.range)) continue
            val value = group.value
            val digitCount = value.count { it.isDigit() }
            val upperCount = value.count { it in 'A'..'Z' }
            if (digitCount >= 2 && upperCount >= 1) {
                result.add(
                    Candidate(
                        code = value,
                        start = group.range.first,
                        end = group.range.last + 1,
                        isPureDigits = false,
                        isPrefixed = false,
                    )
                )
            }
        }

        return result
    }

    private fun isFalsePositive(text: String, candidate: Candidate): Boolean {
        val code = candidate.code
        val prefixStart = (candidate.start - 16).coerceAtLeast(0)
        val suffixEnd = (candidate.end + 16).coerceAtMost(text.length)
        val before = text.substring(prefixStart, candidate.start)
        val after = text.substring(candidate.end, suffixEnd)

        // Known bank/carrier hotlines
        if (code in KNOWN_HOTLINES) return true

        // Currency / decimal amounts
        if (CURRENCY_PREFIX_REGEX.containsMatchIn(before)) return true
        if (DECIMAL_PREFIX_REGEX.containsMatchIn(before)) return true
        if (CURRENCY_SUFFIX_REGEX.containsMatchIn(after)) return true

        // Dates, years, times, or validity durations
        if (DATE_TIME_SUFFIX_REGEX.containsMatchIn(after)) return true
        if (DATE_TIME_PREFIX_REGEX.containsMatchIn(before)) return true
        if (candidate.isPureDigits && code.length == 4) {
            val year = code.toIntOrNull()
            if (year != null && year in 1990..2099 && YEAR_PREFIX_REGEX.containsMatchIn(before)) {
                return true
            }
        }

        // Non-OTP promo / order / zip / error codes
        if (NON_OTP_BEFORE_CANDIDATE_REGEX.containsMatchIn(before)) return true

        // Phone numbers / hotlines (skip hyphen checks for valid parcel pickup codes like 12-3-4567)
        if (!candidate.isPickupCode) {
            if (PHONE_PREFIX_REGEX.containsMatchIn(before)) return true
            if (PHONE_HYPHEN_SUFFIX_REGEX.containsMatchIn(after)) return true
            if (SPACE_PHONE_BEFORE_REGEX.containsMatchIn(before) && SPACE_PHONE_AFTER_REGEX.containsMatchIn(after)) {
                return true
            }
        }

        // Card / phone / order tail numbers
        if (TAIL_PREFIX_REGEX.containsMatchIn(before)) return true

        return false
    }

    private fun minKeywordDistance(candidate: Candidate, keywords: List<Span>): Int {
        var best = Int.MAX_VALUE
        for (kw in keywords) {
            val dist = when {
                candidate.start >= kw.end -> candidate.start - kw.end
                kw.start >= candidate.end -> kw.start - candidate.end
                else -> 0
            }
            if (dist < best) best = dist
        }
        return best
    }
}
