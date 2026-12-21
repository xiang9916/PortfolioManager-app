package io.portfoliomanager.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class DocumentIoTest {
    private fun utf8(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)

    private fun gb18030(text: String): ByteArray = text.toByteArray(Charset.forName("GB18030"))

    private fun zipMagic(): ByteArray = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x06, 0x00)

    private fun unknownBinary(): ByteArray = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x7F, 0x80.toByte(), 0xFF.toByte(), 0x10)

    @Test
    fun xlsxZipMagicWinsRegardlessOfExtension() {
        assertEquals(ImportFileKind.BUDGET_XLSX, detectImportKind("shared-file.bin", zipMagic()))
        assertEquals(ImportFileKind.BUDGET_XLSX, detectImportKind(null, zipMagic()))
    }

    @Test
    fun xlsxExtensionFallback() {
        assertEquals(ImportFileKind.BUDGET_XLSX, detectImportKind("Budget.XLSX", unknownBinary()))
    }

    @Test
    fun jsonWithUtf8BomAndLeadingWhitespace() {
        val bytes = utf8("\uFEFF  \n\t{\"schema_version\": 10, \"assets\": []}")
        assertEquals(ImportFileKind.JSON_BACKUP, detectImportKind("shared", bytes))
        assertEquals(ImportFileKind.JSON_BACKUP, detectImportKind(null, bytes))
    }

    @Test
    fun plainJsonObjectWithoutExtension() {
        assertEquals(ImportFileKind.JSON_BACKUP, detectImportKind(null, utf8("{\"assets\":[],\"holdings\":[]}")))
        assertEquals(ImportFileKind.JSON_BACKUP, detectImportKind("upload.dat", utf8("{}")))
    }

    @Test
    fun jsonExtensionFallback() {
        assertEquals(ImportFileKind.JSON_BACKUP, detectImportKind("backup.json", unknownBinary()))
    }

    @Test
    fun cardLedgerCsvWithUtf8Bom() {
        val csv = "\uFEFF日期,类型,分类,账户,转入账户,金额,币种,转入金额,转入币种,关联证券,标签,备注,UUID,二级子分类\r\n" +
            "示例日期,示例类型,示例分类,示例账户,,示例金额,CNY,,,示例证券,示例标签,示例备注,示例UUID,示例子分类"
        assertEquals(ImportFileKind.CSV_LEDGER, detectImportKind("ledger.csv", utf8(csv)))
        assertEquals(ImportFileKind.CSV_LEDGER, detectImportKind("shared", utf8(csv)))
    }

    @Test
    fun wechatCsvMetadataPrefixWithUtf8() {
        val csv = listOf(
            "微信支付账单明细",
            "微信昵称：虚构用户",
            "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注",
            "示例时间,示例类型,示例商户,示例商品,支出,示例金额,示例方式,示例状态,示例单号,示例商户单号,示例备注",
        ).joinToString("\r\n")
        assertEquals(ImportFileKind.CSV_LEDGER, detectImportKind("wechat", utf8(csv)))
    }

    @Test
    fun alipayCsvMetadataPrefixWithUtf8() {
        val csv = listOf(
            "支付宝交易记录明细查询",
            "账号：[虚构账号]",
            "交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注",
            "示例时间,示例分类,示例对方,示例账号,示例说明,支出,示例金额,示例方式,示例状态,示例订单号,示例商家订单号,示例备注",
        ).joinToString("\r\n")
        assertEquals(ImportFileKind.CSV_LEDGER, detectImportKind("alipay", utf8(csv)))
    }

    @Test
    fun gb18030CsvIsDetected() {
        val csv = "日期,类型,分类,账户,金额,币种\r\n示例日期,示例类型,示例分类,示例账户,示例金额,CNY"
        assertEquals(ImportFileKind.CSV_LEDGER, detectImportKind("示例账单", gb18030(csv)))
    }

    @Test
    fun genericCommaSeparatedTextIsDetected() {
        assertEquals(ImportFileKind.CSV_LEDGER, detectImportKind(null, utf8("alpha,beta,gamma\n1,2,3")))
    }

    @Test
    fun csvExtensionFallback() {
        assertEquals(ImportFileKind.CSV_LEDGER, detectImportKind("bill.csv", unknownBinary()))
    }

    @Test
    fun unknownBinaryWithoutKnownExtensionIsNull() {
        assertNull(detectImportKind(null, unknownBinary()))
        assertNull(detectImportKind("photo.bin", unknownBinary()))
        assertNull(detectImportKind("plain.txt", unknownBinary()))
    }

    @Test
    fun emptyBytesOnlyUsesExtensionFallback() {
        assertNull(detectImportKind(null, ByteArray(0)))
        assertNull(detectImportKind("note.txt", ByteArray(0)))
        assertEquals(ImportFileKind.CSV_LEDGER, detectImportKind("empty.csv", ByteArray(0)))
        assertEquals(ImportFileKind.JSON_BACKUP, detectImportKind("empty.json", ByteArray(0)))
        assertEquals(ImportFileKind.BUDGET_XLSX, detectImportKind("empty.xlsx", ByteArray(0)))
    }

    @Test
    fun mimeTypesForEachKindCoverCoreAndCompatibilityTypes() {
        val json = mimeTypesFor(ImportFileKind.JSON_BACKUP)
        assertTrue(json.contains("application/json"))
        assertTrue(json.contains("text/plain"))
        assertTrue(json.contains("application/octet-stream"))
        assertTrue(json.contains("*/*"))

        val csv = mimeTypesFor(ImportFileKind.CSV_LEDGER)
        assertTrue(csv.contains("text/csv"))
        assertTrue(csv.contains("text/comma-separated-values"))
        assertTrue(csv.contains("text/plain"))
        assertTrue(csv.contains("application/vnd.ms-excel"))
        assertTrue(csv.contains("application/octet-stream"))
        assertTrue(csv.contains("*/*"))

        val xlsx = mimeTypesFor(ImportFileKind.BUDGET_XLSX)
        assertTrue(xlsx.contains("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
        assertTrue(xlsx.contains("application/vnd.ms-excel"))
        assertTrue(xlsx.contains("application/octet-stream"))
        assertTrue(xlsx.contains("*/*"))

        for (kind in ImportFileKind.entries) {
            val types = mimeTypesFor(kind)
            assertTrue(types.isNotEmpty())
            assertEquals(types.size, types.toSet().size)
            assertTrue(types.all { it.contains("/") })
        }
    }
}

