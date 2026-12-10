package jp.bulud.island

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Normalizer

enum class NavigationRouteKind { Rail, NationalRoad, PrefecturalRoad, Expressway, TollRoad }

data class NavigationRouteBadge(
    val kind: NavigationRouteKind,
    val label: String,
    val code: String,
    val lineColor: Long = 0L,
    val squareRailMark: Boolean = false,
)

internal object NavigationRouteBadges {
    private data class RailLine(val badge: NavigationRouteBadge, val operator: Regex?)
    private val road = Regex("""(国道|[都道府県]道)\s*([1-9][0-9]{0,2})(?=\s*号|(?:\s|[)）、,・·/]|$))(?!\s*(?:km|m|分|駅))""")
    private val expresswayCode = Regex("""(?<![A-Za-z0-9])(E[1-9][0-9]?A?|C[1-9]|CA)(?![A-Za-z0-9])""")
    private val expresswayName = Regex("""([一-龯々ぁ-んァ-ヶA-Za-z0-9]{1,12}(?:高速道路|自動車道|高速|道))""")
    private val expresswayHint = Regex("""(高速道路|自動車道|首都高|阪神高速|名古屋高速|福岡高速|北九州高速|広島高速|圏央道|外環道|新東名|新名神|東名高速|名神高速|中央道|関越道|東北道|常磐道|東関東道|京葉道路|第三京浜|横浜横須賀道路|Expressway|Highway)""", RegexOption.IGNORE_CASE)
    private val tollRoadHint = Regex("""([一-龯々ぁ-んァ-ヶA-Za-z0-9]{0,12}(?:有料道路|有料|ターンパイク|アクアライン)|Toll\s*Road)""", RegexOption.IGNORE_CASE)
    private val unnumberedRail = Regex("""(?:^|[\s・·(（「:：])([一-龯々ぁ-んァ-ヶA-Z]{2,16}(?:新幹線|線))(?=$|[\s・·)）」:：]|(?:方面|に乗|で|へ|の))""")
    private val tokyoMetro = Regex("東京メトロ|Tokyo Metro", RegexOption.IGNORE_CASE)
    private val toei = Regex("都営|Toei", RegexOption.IGNORE_CASE)
    private val osakaMetro = Regex("Osaka Metro|大阪メトロ|大阪市営地下鉄", RegexOption.IGNORE_CASE)
    private val sapporo = Regex("札幌|Sapporo", RegexOption.IGNORE_CASE)
    private val sendai = Regex("仙台|Sendai", RegexOption.IGNORE_CASE)
    private val kyoto = Regex("京都市営地下鉄|京都市交通局|京都市地下鉄|Kyoto (?:City )?Subway", RegexOption.IGNORE_CASE)
    private val fukuoka = Regex("福岡市地下鉄|福岡市営地下鉄|Fukuoka (?:City )?Subway", RegexOption.IGNORE_CASE)
    private val lines = listOf(
        // JR East station numbering and JR West's Kinki route map.
        rail("京浜東北線", "JK", 0xFF00A7E3, square = true),
        rail("中央線快速", "JC", 0xFFF15A24, square = true),
        rail("中央・総武線", "JB", 0xFFEAB600, square = true),
        rail("総武線各駅停車", "JB", 0xFFEAB600, square = true),
        rail("山手線", "JY", 0xFF80C241, square = true),
        rail("大阪環状線", "O", 0xFFE73436, square = true),
        rail("JR京都線", "A", 0xFF3184CE, square = true),
        rail("JR神戸線", "A", 0xFF3184CE, square = true),
        rail("JR東西線", "H", 0xFFD668A4, square = true),
        // Tokyo Metro's network legend and Toei's station numbering.
        rail("銀座線", "G", 0xFFF9A719),
        rail("丸ノ内線", "M", 0xFFF62E36),
        rail("日比谷線", "H", 0xFFB5B5AC),
        rail("東西線", "T", 0xFF00B2DD, tokyoMetro),
        rail("千代田線", "C", 0xFF00BB85),
        rail("有楽町線", "Y", 0xFFC6A85E),
        rail("半蔵門線", "Z", 0xFF8F76D6),
        rail("南北線", "N", 0xFF00AC98, tokyoMetro),
        rail("副都心線", "F", 0xFFA06D42),
        rail("浅草線", "A", 0xFFE85298),
        rail("三田線", "I", 0xFF0079C2),
        rail("新宿線", "S", 0xFF99AD15, toei),
        rail("大江戸線", "E", 0xFFB6007A),
        // Osaka Metro route-map legend. Central Line requires the operator name.
        rail("御堂筋線", "M", 0xFFCE4D40),
        rail("谷町線", "T", 0xFF964094),
        rail("四つ橋線", "Y", 0xFF3776BC),
        rail("中央線", "C", 0xFF00A357, osakaMetro),
        rail("千日前線", "S", 0xFFE26B9E),
        rail("堺筋線", "K", 0xFF9E5D41),
        rail("長堀鶴見緑地線", "N", 0xFFADD045),
        rail("今里筋線", "I", 0xFFF29237),
        rail("南港ポートタウン線", "P", 0xFF00A6CB),
        rail("ニュートラム", "P", 0xFF00A6CB),
        // Municipal railway guides; shared names require an operator or city.
        rail("東豊線", "H", 0xFF1682CA),
        rail("東西線", "T", 0xFFE68324, sapporo),
        rail("南北線", "N", 0xFF008D55, sapporo),
        rail("東西線", "T", 0xFF00A7E3, sendai),
        rail("南北線", "N", 0xFF00856C, sendai),
        rail("ブルーライン", "B", 0xFF0874BC),
        rail("グリーンライン", "G", 0xFF279853),
        rail("東山線", "H", 0xFFF6C900),
        rail("名城線", "M", 0xFF8C5688),
        rail("名港線", "E", 0xFF8C5688),
        rail("鶴舞線", "T", 0xFF009EDC),
        rail("桜通線", "S", 0xFFDB3B43),
        rail("上飯田線", "K", 0xFFE47BA5),
        rail("烏丸線", "K", 0xFF17824F),
        rail("東西線", "T", 0xFFD84B3E, kyoto),
        rail("西神・山手線", "S", 0xFF008B50),
        rail("北神線", "S", 0xFF9B7343),
        rail("海岸線", "K", 0xFF087ABE),
        rail("空港線", "K", 0xFFEA771C, fukuoka),
        rail("箱崎線", "H", 0xFF087FBC),
        rail("七隈線", "N", 0xFF159B68),
    )

    private fun rail(label: String, code: String, color: Long, operator: Regex? = null, square: Boolean = false) =
        RailLine(NavigationRouteBadge(NavigationRouteKind.Rail, label, code, color, square), operator)

    fun findRoad(fields: List<String>): NavigationRouteBadge? {
        val normalized = fields.map { Normalizer.normalize(it, Normalizer.Form.NFKC) }
        normalized.firstNotNullOfOrNull { field ->
            val matches = road.findAll(field).map { match ->
                val (prefix, number) = match.destructured
                val kind = if (prefix == "国道") NavigationRouteKind.NationalRoad else NavigationRouteKind.PrefecturalRoad
                NavigationRouteBadge(kind, prefix + number + "号", number)
            }.distinct().toList()
            if (matches.size > 1) return null
            matches.singleOrNull()
        }?.let { return it }

        normalized.firstNotNullOfOrNull { field ->
            val tollMatch = tollRoadHint.find(field) ?: return@firstNotNullOfOrNull null
            val label = tollMatch.value.trim().ifBlank { "有料道路" }
            val code = expresswayCode.find(field)?.groupValues?.get(1) ?: "有料"
            NavigationRouteBadge(NavigationRouteKind.TollRoad, label, code)
        }?.let { return it }

        return normalized.firstNotNullOfOrNull { field ->
            val codeMatch = expresswayCode.find(field)?.groupValues?.get(1)
            val hasHint = expresswayHint.containsMatchIn(field)
            if (codeMatch == null && !hasHint) return@firstNotNullOfOrNull null
            val label = expresswayName.find(field)?.groupValues?.get(1)
                ?: expresswayHint.find(field)?.value
                ?: codeMatch
                ?: "高速道路"
            NavigationRouteBadge(NavigationRouteKind.Expressway, label, codeMatch ?: "高速")
        }
    }

    fun findRail(fields: List<String>): NavigationRouteBadge? {
        val normalized = fields.map { Normalizer.normalize(it, Normalizer.Form.NFKC) }
        return normalized.firstNotNullOfOrNull { text ->
            val matches = lines.filter { line ->
                val label = line.badge.label
                text.contains(label) && (line.operator == null || normalized.any(line.operator::containsMatchIn)) &&
                    !(label == "東西線" && text.contains("JR東西線")) &&
                    !(label == "新宿線" && text.contains("西武新宿線")) &&
                    !(label == "山手線" && text.contains("西神"))
            }.map(RailLine::badge)
            when {
                matches.distinctBy { it.code to it.lineColor }.size == 1 -> matches.first()
                matches.isNotEmpty() -> null
                else -> unnumberedRail.find(text)?.groupValues?.get(1)?.takeUnless {
                    it.endsWith("番線") || it.endsWith("車線") || it.endsWith("路線") || road.containsMatchIn(text)
                }?.let { NavigationRouteBadge(NavigationRouteKind.Rail, it, "") }
            }
        }
    }
}

private val nationalShield = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    // Simplified outline of MLIT sign 118-A, with its convex crown and rounded tip.
    moveTo(w * .5f, h * .035f)
    cubicTo(w * .76f, h * .035f, w * .985f, h * .115f, w * .985f, h * .245f)
    cubicTo(w * .985f, h * .52f, w * .67f, h * .97f, w * .5f, h * .97f)
    cubicTo(w * .33f, h * .97f, w * .015f, h * .52f, w * .015f, h * .245f)
    cubicTo(w * .015f, h * .115f, w * .24f, h * .035f, w * .5f, h * .035f)
    close()
}

private val prefecturalShield = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    moveTo(w * .24f, h * .08f)
    lineTo(w * .76f, h * .08f)
    lineTo(w * .98f, h * .5f)
    lineTo(w * .76f, h * .92f)
    lineTo(w * .24f, h * .92f)
    lineTo(w * .02f, h * .5f)
    close()
}

internal fun navigationRouteGlyphFraction(badge: NavigationRouteBadge, expanded: Boolean): Float {
    val isHighwaySign = badge.kind == NavigationRouteKind.Expressway || badge.kind == NavigationRouteKind.TollRoad
    val hasCjk = badge.code.any { it in '\u3040'..'\u9FFF' }
    return when {
        isHighwaySign && hasCjk && expanded -> .40f
        isHighwaySign && hasCjk -> .48f
        isHighwaySign && expanded && badge.code.length > 2 -> .42f
        isHighwaySign && expanded -> .48f
        isHighwaySign && badge.code.length > 2 -> .46f
        isHighwaySign -> .54f
        hasCjk && expanded -> .34f
        hasCjk -> .36f
        expanded && badge.code.length > 2 -> .49f
        expanded && badge.code.length == 2 -> .55f
        expanded -> .61f
        badge.code.length > 2 -> .36f
        else -> .44f
    }
}

internal fun navigationRouteMarkWidth(
    badge: NavigationRouteBadge,
    diameter: Float,
    expanded: Boolean = false,
): Float {
    val isHighwaySign = badge.kind == NavigationRouteKind.Expressway || badge.kind == NavigationRouteKind.TollRoad
    if (!isHighwaySign) return diameter
    val hasCjk = badge.code.any { it in '\u3040'..'\u9FFF' }
    val widthFactor = when {
        hasCjk && expanded -> 1.32f
        hasCjk -> 1.48f
        badge.code.length > 2 && expanded -> 1.24f
        badge.code.length > 2 -> 1.42f
        expanded -> 1.12f
        else -> 1.24f
    }
    return diameter * widthFactor
}

@Composable
internal fun NavigationRouteMark(badge: NavigationRouteBadge, diameter: Float, expanded: Boolean = false) {
    val rail = badge.kind == NavigationRouteKind.Rail
    val isHighwaySign = badge.kind == NavigationRouteKind.Expressway || badge.kind == NavigationRouteKind.TollRoad
    val glyphFraction = navigationRouteGlyphFraction(badge, expanded)
    // The number is part of the symbol. Size it relative to the shield and expose its full label to TalkBack.
    val fontSize = with(LocalDensity.current) { (diameter * glyphFraction).dp.toSp() }
    val shape = when (badge.kind) {
        NavigationRouteKind.Rail -> if (badge.squareRailMark) RoundedCornerShape(25) else CircleShape
        NavigationRouteKind.NationalRoad -> nationalShield
        NavigationRouteKind.PrefecturalRoad -> prefecturalShield
        NavigationRouteKind.Expressway, NavigationRouteKind.TollRoad -> RoundedCornerShape(22)
    }
    val fillColor = when (badge.kind) {
        NavigationRouteKind.Rail -> Color.White
        NavigationRouteKind.NationalRoad, NavigationRouteKind.PrefecturalRoad -> Color(0xFF1C63B7)
        NavigationRouteKind.Expressway -> Color(0xFF007B43)
        NavigationRouteKind.TollRoad -> Color(0xFF006E54)
    }
    val borderColor = when (badge.kind) {
        NavigationRouteKind.Rail -> Color(badge.lineColor)
        NavigationRouteKind.Expressway -> Color.White
        NavigationRouteKind.TollRoad -> Color(0xFFF6C900)
        NavigationRouteKind.NationalRoad, NavigationRouteKind.PrefecturalRoad -> null
    }
    val borderWidth = when {
        rail -> diameter * .105f
        isHighwaySign && !expanded -> diameter * .055f
        else -> diameter * .075f
    }
    val boxWidth = navigationRouteMarkWidth(badge, diameter, expanded)
    Box(
        Modifier.size(width = boxWidth.dp, height = diameter.dp).background(fillColor, shape)
            .then(if (borderColor != null) Modifier.border(borderWidth.dp, borderColor, shape) else Modifier)
            .clearAndSetSemantics { contentDescription = badge.label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            badge.code,
            style = IslandTypography.labelSmall.copy(
                color = if (rail) Color(0xFF171717) else Color.White,
                fontSize = fontSize,
                lineHeight = fontSize,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp,
            ),
            modifier = if (badge.kind == NavigationRouteKind.NationalRoad) Modifier.offset(y = (-diameter * .065f).dp)
                else Modifier,
            maxLines = 1,
            softWrap = false,
        )
    }
}
