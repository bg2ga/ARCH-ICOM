package uk.hamdigital.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DxccLocalizationTest {
    @Test fun mainlandProvinceRangesFollowThePublishedAllocation() {
        assertEquals("北京市", DxccLocalization.provinceFor("BY1AA"))
        assertEquals("黑龙江省", DxccLocalization.provinceFor("BG2AA"))
        assertEquals("吉林省", DxccLocalization.provinceFor("BG2IA"))
        assertEquals("辽宁省", DxccLocalization.provinceFor("BG2QA"))
        assertEquals("广东省", DxccLocalization.provinceFor("BH7JAG"))
        assertEquals("四川省", DxccLocalization.provinceFor("BG8AA"))
        assertEquals("新疆维吾尔自治区", DxccLocalization.provinceFor("BG0AA"))
        assertEquals("西藏自治区", DxccLocalization.provinceFor("BG0GA"))
    }

    @Test fun chineseDisplayShowsFlagCountryAndProvince() {
        assertEquals("🇨🇳 广东省", DxccLocalization.display("China", "BH7JAG", true))
        assertEquals("🇯🇵 日本", DxccLocalization.display("Japan", "JA1AAA", true))
        assertEquals("🇨🇳 中国台湾", DxccLocalization.display("Taiwan", "BV2AAA", true))
        assertEquals("🇨🇳 中国香港", DxccLocalization.display("Hong Kong", "VR2AAA", true))
    }

    @Test fun englishModeKeepsEnglishCountryButRetainsFlag() {
        val text = DxccLocalization.display("China", "BH7JAG", false)
        assertEquals("🇨🇳 China", text)
        assertTrue(!text.contains("广东"))
    }

    @Test fun generatedTableCoversTheCurrentCtyEntityNames() {
        val cty = java.io.File("src/main/assets/cty.dat")
        if (!cty.isFile) return
        val missing = cty.readLines().filter { ':' in it }.map { it.substringBefore(':').trim() }
            .filter { DxccLocalization.countryInfo(it) == null }
        assertTrue("Missing Chinese DXCC entries: $missing", missing.isEmpty())
    }
}