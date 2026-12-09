package id.arthanesia.app

import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionSyncContractTest {
    @Test
    fun cloudPullIncludesTheFullCurrencySnapshot() {
        val columns = TRANSACTION_SYNC_SELECT_COLUMNS.split(",").toSet()

        assertTrue(columns.contains("amount_base"))
        assertTrue(columns.contains("currency"))
        assertTrue(columns.contains("base_currency"))
        assertTrue(columns.contains("exchange_rate"))
        assertTrue(columns.contains("client_ref"))
    }
}
