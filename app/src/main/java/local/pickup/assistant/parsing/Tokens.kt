package local.pickup.assistant.parsing

internal object Tokens {
    private const val token = """([A-Za-z0-9][A-Za-z0-9-]{0,22})(?![A-Za-z0-9-]|[:./]\d)"""
    private const val quote = """[“”"'‘’「」『』《》]?"""
    private const val start = """\s{0,6}(?:为|是)?\s{0,6}:?\s{0,6}""" + quote + """\s{0,6}"""
    const val wrapped = start + token + """\s{0,6}""" + quote + """\s{0,6}"""
    private val label = Regex("""(?:取件码|提货码|领取码|开柜码|取货码|自提码)""" + wrapped)
    private val instruction = Regex("""(?:请用|请使用|凭|使用)""" + wrapped +
        """(?=(?:到|至|前往|在|领取|取|开柜|自提|提取|提货|去|可取))""")
    private val reversed = Regex("""(?:^|[，,。:\s])""" + quote + token + quote + """(?=是您的取件码|为取件码|为您的取件码)""")
    private val another = Regex("""^[、,，/或和及]\s{0,4}""" + quote + token)
    private val timeOrDate = Regex("""(?:19|20)\d\d-(?:0?[1-9]|1[0-2])-(?:0?[1-9]|[12]\d|3[01])|(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])""")
    private val rejectSuffix = Regex("""^(?:元|块|号|单元|层|室|楼|栋|年|月|日|点|时|分|秒|折|路|%|％|\d)""")
    private val trackingNumber = Regex("""[A-Za-z]{1,4}\d{10,}""")
    private val phone = Regex("""(?:86-?)?1[3-9]\d-?\d{4}-?\d{4}|0\d{2,3}-\d{7,8}|400-\d{3}-\d{4}""")

    fun valid(code: String): Boolean =
        code.length in 2..20 && code.any { it in '0'..'9' } && !code.endsWith('-') &&
            "--" !in code && !timeOrDate.matches(code) && !phone.matches(code) &&
            !(code.length >= 10 && code.all { it.isDigit() }) &&
            !trackingNumber.matches(code)

    fun candidates(body: String): Set<String> = buildSet {
        for (rule in listOf(label, instruction, reversed)) {
            for (hit in rule.findAll(body)) {
                val value = hit.groupValues[1]
                val after = body.substring(hit.range.last + 1, minOf(body.length, hit.range.last + 35))
                if (valid(value) && !rejectSuffix.containsMatchIn(after)) add(value)
                val extra = another.find(after) ?: continue
                val next = extra.groupValues[1]
                val suffix = after.substring(extra.range.last + 1).trimStart()
                if (valid(next) && !rejectSuffix.containsMatchIn(suffix)) add(next)
            }
        }
    }

    private val tail = Regex("""(?:运单(?:号)?尾号|快递尾号|包裹尾号|(?:快递|包裹|运单)\s{0,4}:?\s{0,4}\*+)(?:为|是)?\s{0,4}:?\s{0,4}([0-9]{3,10})(?!\d)""")
    private val deadline = Regex("""(?<!\d)((?:[01]?\d|2[0-3]):[0-5]\d)\s{0,3}(?=前|之前|截止)""")
    private val labeledTime = Regex("""(?:截止时间|取件截止|最晚取件时间)\s{0,4}:?\s{0,4}((?:[01]?\d|2[0-3]):[0-5]\d)(?!\d)""")
    private val address = Regex("""(?:取件地址|详细地址|地址)\s{0,3}:\s{0,3}([^，,。；;\n]{1,100})""")
    private val location = Regex("""(?:取件地点\s*[:]|已到达?|已放至|已放在|已存放至|已存入|已存放在|已放入|已投放至|已投至|请到|请前往|请至)([^，,。；;!！\n]{1,80}?)(?=领取|取件(?!区|点|处|中心|柜)|取快递|取包裹|取运单|凭|[，,。；;!\n]|$)""")
    private val station = Regex("""已由([^，,。；;\n]{1,64}?)(?:免费)?暂存""")
    private val destination = Regex("""(?:取件码|提货码|取货码|自提码|领取码|开柜码|请用|请使用|凭|使用)""" + wrapped +
        """(?:到|至|前往|去)\s{0,6}([^，,。；;!！\n]{1,80}?)(?=取件(?!区|点|处|中心|柜)|取包裹|领取|取快递|取货|自提(?!点|区|柜)|取(?:您的?)?(?:运单|快递|包裹|尾号)|[，,。；;!！\n]|$)""")
    private val invalidPlace = Regex("""^(?:(?:站|达|件|货|柜|店|啦|了)$|您|请|取件码|时间|:|\d{1,2}:)""")

    fun details(body: String): Map<String, Set<String>> {
        fun Regex.values() = findAll(body).map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.toSet()
        fun place(value: String) = value.trim().removeSuffix("人工货架")
            .removeSuffix("递驿智选").trim().ifBlank { value.trim() }
        val places = location.values().map(::place).filterNot { invalidPlace.containsMatchIn(it) }.toSet()
        val destinations = destination.findAll(body).filter { valid(it.groupValues[1]) }.map { place(it.groupValues[2]) }
            .filterNot { it.isBlank() || it == "人工货架" || invalidPlace.containsMatchIn(it) }.toSet()
        return mapOf(
            "tail" to tail.values(), "deadline" to (deadline.values() + labeledTime.values()),
            "address" to address.values(), "station" to station.values(),
            "location" to places.ifEmpty { destinations }
        )
    }
}
