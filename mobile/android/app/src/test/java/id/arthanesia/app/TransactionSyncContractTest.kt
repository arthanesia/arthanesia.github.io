package id.arthanesia.app

import org.junit.Assert.assertEquals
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

    @Test
    fun importedCloudClientReferenceIsPreservedOnUpload() {
        assertEquals(
            "web-transaction-uuid",
            transactionClientRefForSync("user-123", 456L, "web-transaction-uuid")
        )
    }

    @Test
    fun localTransactionsReceiveAStableUserScopedClientReference() {
        assertEquals(
            "user-123-456",
            transactionClientRefForSync("user-123", 456L, null)
        )
    }

    @Test
    fun importedCloudReferenceMapsToAStableLocalId() {
        val first = localTransactionIdForClientRef("user-123", "web-transaction-uuid")
        val second = localTransactionIdForClientRef("user-123", "web-transaction-uuid")
        assertEquals(first, second)
    }
}
