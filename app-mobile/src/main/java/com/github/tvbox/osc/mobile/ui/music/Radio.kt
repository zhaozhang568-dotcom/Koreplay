package com.github.tvbox.osc.mobile.ui.music

import org.json.JSONArray

/** 电台台：广播电台 / DJ 两类，直播流直接交给现有音乐播放器。 */
internal data class RadioStation(
    val id: String,
    val name: String,
    val streamUrl: String,
    val cover: String = "",
    val tags: String = "",
    val country: String = "",
    val countryCode: String = "",
    val state: String = "",
    val region: String = "其他",
    val language: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val popularity: Int = 0,
    val kind: String = "broadcast",
) {
    fun toSong(): Song = Song(
        source = "radio",
        songmid = streamUrl,
        name = name,
        singer = listOf(
            if (kind == "dj") "DJ 电台" else "广播电台",
            region,
            language,
        ).filter { it.isNotBlank() && it != "其他" }.distinct().joinToString(" · "),
        albumName = "直播中",
        img = cover,
    )
}

internal object Radio {
    // Radio Browser 社区电台索引：免费、无需钥匙，台站每日在线检测。
    private val servers = listOf(
        "https://de1.api.radio-browser.info",
        "https://api.radio-browser.info",
    )

    fun load(kind: String): List<RadioStation> {
        val queries = if (kind == "dj") {
            listOf(
                // 中文 DJ 台优先拉，地区筛选里能直接找到国内台。
                "tag=dj&countrycode=CN&order=clickcount&reverse=true&hidebroken=true&limit=60",
                "tag=electronic&language=chinese&order=clickcount&reverse=true&hidebroken=true&limit=40",
            ) + listOf("dj", "electronic", "dance", "house", "techno").map { tag ->
                "tag=${Http.enc(tag)}&order=clickcount&reverse=true&hidebroken=true&limit=40"
            }
        } else {
            listOf(
                // 拉宽国内台数量，省市地区才补得全；中文台再补一轮兜底。
                "countrycode=CN&order=clickcount&reverse=true&hidebroken=true&limit=300",
                "language=chinese&order=clickcount&reverse=true&hidebroken=true&limit=120",
                "countrycode=HK&order=clickcount&reverse=true&hidebroken=true&limit=40",
                "countrycode=TW&order=clickcount&reverse=true&hidebroken=true&limit=40",
                "countrycode=MO&order=clickcount&reverse=true&hidebroken=true&limit=20",
            )
        }
        val out = LinkedHashMap<String, RadioStation>()
        var lastError: Exception? = null
        for (query in queries) {
            var got = false
            for (server in servers) {
                try {
                    val r = Http.get(
                        "$server/json/stations/search?$query",
                        headers = mapOf("User-Agent" to "Yingshiche/1.8 (Android)"),
                        timeoutMs = 20000,
                    )
                    if (r.status !in 200..299) throw IllegalStateException("电台列表 HTTP ${r.status}")
                    parse(r.text, kind).forEach { station ->
                        val old = out[station.id]
                        // 同一台后一轮带地区时补上，不让先到的空地区占位。
                        if (old == null || (old.region == "其他" && station.region != "其他")) {
                            out[station.id] = station
                        }
                    }
                    got = true
                    break
                } catch (e: Exception) {
                    lastError = e
                }
            }
            if (!got && out.isEmpty()) continue
        }
        if (out.isEmpty()) throw lastError ?: IllegalStateException("电台列表没拉到")
        // 中文台优先，其次按热度；地区筛选不改变这个顺序。
        return out.values.sortedWith(
            compareByDescending<RadioStation> { it.isChinese() }
                .thenByDescending { it.popularity }
                .thenBy { it.name }
        )
    }

    private fun RadioStation.isChinese(): Boolean =
        countryCode in setOf("CN", "HK", "TW", "MO") ||
            language.contains("chinese", true) || language.contains("中文") ||
            name.any { it in '\u4e00'..'\u9fff' }

    private fun parse(text: String, kind: String): List<RadioStation> {
        val arr = JSONArray(text)
        val out = mutableListOf<RadioStation>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("lastcheckok", 1) != 1) continue
            val url = o.optString("url_resolved").ifBlank { o.optString("url") }.trim()
            val name = cleanText(o.optString("name"))
            if (!url.startsWith("http") || name.isBlank()) continue
            val tags = cleanText(o.optString("tags")).replace(",", " · ")
            val country = cleanText(o.optString("country"))
            val countryCode = o.optString("countrycode").trim().uppercase()
            val state = cleanText(o.optString("state"))
            out.add(
                RadioStation(
                    id = o.optString("stationuuid").ifBlank { url },
                    name = name,
                    streamUrl = url,
                    cover = o.optString("favicon").trim(),
                    tags = tags,
                    country = country,
                    countryCode = countryCode,
                    state = state,
                    region = inferRegion(name, tags, country, countryCode, state, o.optString("iso_3166_2")),
                    language = cleanText(o.optString("language")),
                    codec = o.optString("codec").trim(),
                    bitrate = o.optInt("bitrate", 0),
                    popularity = o.optInt("clickcount", 0) + o.optInt("votes", 0),
                    kind = kind,
                )
            )
        }
        return out
    }

    /**
     * 地区补全：先认源里 state / iso_3166_2，再从台名和标签推断省市，
     * 都认不出归「其他」。国内台归到省（直辖市/港澳台单独成区），国外台归国家。
     */
    internal fun inferRegion(
        name: String, tags: String, country: String,
        countryCode: String, state: String, iso31662: String = "",
    ): String {
        val stateRegion = normalizePlace(state)
        if (stateRegion != null) return stateRegion
        isoRegion(iso31662)?.let { return it }
        val text = "$name $tags"
        normalizePlace(text)?.let { return it }
        return when (countryCode) {
            "CN" -> if (text.contains("中国") || text.contains("中央") || text.contains("全国")) "全国" else "其他"
            "HK" -> "香港"
            "TW" -> "台湾"
            "MO" -> "澳门"
            else -> country.ifBlank { "其他" }
        }
    }

    private fun isoRegion(code: String): String? {
        val c = code.trim().uppercase()
        if (!c.startsWith("CN-")) return null
        return when (c.removePrefix("CN-")) {
            "BJ" -> "北京"; "TJ" -> "天津"; "HE" -> "河北"; "SX" -> "山西"
            "NM" -> "内蒙古"; "LN" -> "辽宁"; "JL" -> "吉林"; "HL" -> "黑龙江"
            "SH" -> "上海"; "JS" -> "江苏"; "ZJ" -> "浙江"; "AH" -> "安徽"
            "FJ" -> "福建"; "JX" -> "江西"; "SD" -> "山东"; "HA" -> "河南"
            "HB" -> "湖北"; "HN" -> "湖南"; "GD" -> "广东"; "GX" -> "广西"
            "HI" -> "海南"; "CQ" -> "重庆"; "SC" -> "四川"; "GZ" -> "贵州"
            "YN" -> "云南"; "XZ" -> "西藏"; "SN" -> "陕西"; "GS" -> "甘肃"
            "QH" -> "青海"; "NX" -> "宁夏"; "XJ" -> "新疆"; "HK" -> "香港"
            "MO" -> "澳门"; "TW" -> "台湾"
            else -> null
        }
    }

    // 省/直辖市/自治区：中文名、简称、英文/拼音写法都认。
    private val provinces: List<Pair<String, List<String>>> = listOf(
        "北京" to listOf("北京", "beijing", "peking"),
        "天津" to listOf("天津", "tianjin"),
        "上海" to listOf("上海", "shanghai"),
        "重庆" to listOf("重庆", "chongqing"),
        "河北" to listOf("河北", "hebei"),
        "山西" to listOf("山西", "shanxi"),
        "内蒙古" to listOf("内蒙古", "inner mongolia", "neimenggu"),
        "辽宁" to listOf("辽宁", "liaoning"),
        "吉林" to listOf("吉林", "jilin"),
        "黑龙江" to listOf("黑龙江", "heilongjiang"),
        "江苏" to listOf("江苏", "jiangsu"),
        "浙江" to listOf("浙江", "zhejiang"),
        "安徽" to listOf("安徽", "anhui"),
        "福建" to listOf("福建", "fujian"),
        "江西" to listOf("江西", "jiangxi"),
        "山东" to listOf("山东", "shandong"),
        "河南" to listOf("河南", "henan"),
        "湖北" to listOf("湖北", "hubei"),
        "湖南" to listOf("湖南", "hunan"),
        "广东" to listOf("广东", "guangdong", "canton"),
        "广西" to listOf("广西", "guangxi"),
        "海南" to listOf("海南", "hainan"),
        "四川" to listOf("四川", "sichuan"),
        "贵州" to listOf("贵州", "guizhou"),
        "云南" to listOf("云南", "yunnan"),
        "西藏" to listOf("西藏", "tibet", "xizang"),
        "陕西" to listOf("陕西", "shaanxi"),
        "甘肃" to listOf("甘肃", "gansu"),
        "青海" to listOf("青海", "qinghai"),
        "宁夏" to listOf("宁夏", "ningxia"),
        "新疆" to listOf("新疆", "xinjiang"),
        "香港" to listOf("香港", "hong kong", "hongkong"),
        "澳门" to listOf("澳门", "macau", "macao"),
        "台湾" to listOf("台湾", "taiwan", "taipei", "台北"),
    )

    // 常见城市 -> 所属省，台名只带城市时也能归位。
    private val cities: List<Pair<String, List<String>>> = listOf(
        "河北" to listOf("石家庄", "唐山", "秦皇岛", "邯郸", "保定", "张家口", "承德", "沧州", "廊坊", "衡水", "邢台"),
        "山西" to listOf("太原", "大同", "阳泉", "长治", "晋城", "朔州", "晋中", "运城", "忻州", "临汾", "吕梁"),
        "内蒙古" to listOf("呼和浩特", "包头", "乌海", "赤峰", "通辽", "鄂尔多斯", "呼伦贝尔", "巴彦淖尔", "乌兰察布"),
        "辽宁" to listOf("沈阳", "大连", "鞍山", "抚顺", "本溪", "丹东", "锦州", "营口", "阜新", "辽阳", "盘锦", "铁岭", "葫芦岛"),
        "吉林" to listOf("长春", "四平", "辽源", "通化", "白山", "松原", "白城", "延边", "延吉"),
        "黑龙江" to listOf("哈尔滨", "齐齐哈尔", "鸡西", "鹤岗", "双鸭山", "大庆", "伊春", "佳木斯", "牡丹江", "黑河", "绥化"),
        "江苏" to listOf("南京", "无锡", "徐州", "常州", "苏州", "南通", "连云港", "淮安", "盐城", "扬州", "镇江", "泰州", "宿迁"),
        "浙江" to listOf("杭州", "宁波", "温州", "嘉兴", "湖州", "绍兴", "金华", "衢州", "舟山", "台州", "丽水"),
        "安徽" to listOf("合肥", "芜湖", "蚌埠", "淮南", "马鞍山", "淮北", "铜陵", "安庆", "黄山", "滁州", "阜阳", "宿州", "六安", "亳州", "池州", "宣城"),
        "福建" to listOf("福州", "厦门", "莆田", "三明", "泉州", "漳州", "南平", "龙岩", "宁德"),
        "江西" to listOf("南昌", "景德镇", "萍乡", "九江", "新余", "鹰潭", "赣州", "吉安", "宜春", "抚州", "上饶"),
        "山东" to listOf("济南", "青岛", "淄博", "枣庄", "东营", "烟台", "潍坊", "济宁", "泰安", "威海", "日照", "临沂", "德州", "聊城", "滨州", "菏泽"),
        "河南" to listOf("郑州", "开封", "洛阳", "平顶山", "安阳", "鹤壁", "新乡", "焦作", "濮阳", "许昌", "漯河", "三门峡", "南阳", "商丘", "信阳", "周口", "驻马店"),
        "湖北" to listOf("武汉", "黄石", "十堰", "宜昌", "襄阳", "鄂州", "荆门", "孝感", "荆州", "黄冈", "咸宁", "随州", "恩施"),
        "湖南" to listOf("长沙", "株洲", "湘潭", "衡阳", "邵阳", "岳阳", "常德", "张家界", "益阳", "郴州", "永州", "怀化", "娄底", "湘西"),
        "广东" to listOf("广州", "深圳", "珠海", "汕头", "佛山", "韶关", "湛江", "肇庆", "江门", "茂名", "惠州", "梅州", "汕尾", "河源", "阳江", "清远", "东莞", "中山", "潮州", "揭阳", "云浮"),
        "广西" to listOf("南宁", "柳州", "桂林", "梧州", "北海", "防城港", "钦州", "贵港", "玉林", "百色", "贺州", "河池", "来宾", "崇左"),
        "海南" to listOf("海口", "三亚", "三沙", "儋州"),
        "四川" to listOf("成都", "自贡", "攀枝花", "泸州", "德阳", "绵阳", "广元", "遂宁", "内江", "乐山", "南充", "眉山", "宜宾", "广安", "达州", "雅安", "巴中", "资阳", "凉山"),
        "贵州" to listOf("贵阳", "六盘水", "遵义", "安顺", "毕节", "铜仁", "黔西南", "黔东南", "黔南"),
        "云南" to listOf("昆明", "曲靖", "玉溪", "保山", "昭通", "丽江", "普洱", "临沧", "楚雄", "红河", "文山", "西双版纳", "大理", "德宏", "怒江", "迪庆"),
        "西藏" to listOf("拉萨", "日喀则", "昌都", "林芝", "山南", "那曲", "阿里"),
        "陕西" to listOf("西安", "铜川", "宝鸡", "咸阳", "渭南", "延安", "汉中", "榆林", "安康", "商洛"),
        "甘肃" to listOf("兰州", "嘉峪关", "金昌", "白银", "天水", "武威", "张掖", "平凉", "酒泉", "庆阳", "定西", "陇南", "临夏", "甘南"),
        "青海" to listOf("西宁", "海东", "海北", "黄南", "海南州", "果洛", "玉树", "海西"),
        "宁夏" to listOf("银川", "石嘴山", "吴忠", "固原", "中卫"),
        "新疆" to listOf("乌鲁木齐", "克拉玛依", "吐鲁番", "哈密", "昌吉", "博尔塔拉", "巴音郭楞", "阿克苏", "克孜勒苏", "喀什", "和田", "伊犁", "塔城", "阿勒泰"),
        "台湾" to listOf("高雄", "台中", "台南", "新竹", "嘉义", "桃园", "基隆"),
    )

    private fun normalizePlace(text: String): String? {
        val t = text.trim().lowercase()
        if (t.isBlank()) return null
        if (t.contains("海南州")) return "青海"
        // 先认省名（长名优先，防「海南州」误认海南省一类），再认城市。
        for ((region, aliases) in provinces) {
            if (aliases.any { t.contains(it) }) return region
        }
        for ((region, names) in cities) {
            if (names.any { t.contains(it) }) return region
        }
        return null
    }
}
