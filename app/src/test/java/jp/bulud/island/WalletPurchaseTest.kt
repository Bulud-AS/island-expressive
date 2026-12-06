package jp.bulud.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WalletPurchaseTest {
    @Test fun extractsOneExplicitYenAmount() {
        assertEquals(1280L, WalletPurchase.yenAmount("購入", "￥１，２８０ ・ VISA •• 1234"))
        assertEquals(1280L, WalletPurchase.yenAmount("1,280 円", "JPY 1280"))
        assertEquals(1280L, WalletPurchase.yenAmount("テスト店舗で1,280円をお支払い"))
    }

    @Test fun skipsUnknownOrAmbiguousAmounts() {
        for (text in listOf("カード •• 1280", "¥12.34", "12.34円", "¥1,28", "CN¥1280", "− 1,280円", "¥0")) {
            assertNull(text, WalletPurchase.yenAmount(text))
        }
        assertNull(WalletPurchase.yenAmount("¥1,280", "合計 ¥2,560"))
        assertNull(WalletPurchase.yenAmount("ご購入の返金", "¥1,280"))
    }
}
