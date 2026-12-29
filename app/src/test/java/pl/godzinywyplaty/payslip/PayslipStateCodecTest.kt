package pl.godzinywyplaty.payslip

import org.junit.Assert.assertEquals
import org.junit.Test

class PayslipStateCodecTest {

    @Test
    fun editingRoundTripsFieldsAndRawText() {
        val state = PayslipUiState.Editing(
            ParsedPayslip(
                fields = listOf(
                    Field(PayslipFields.BRUTTO, "5564.43", 0.9f),
                    Field(PayslipFields.NETTO, "4394.40", 0.55f),
                    Field(PayslipFields.PIT, null, 0f),
                ),
                rawText = "raw ocr text",
            )
        )

        val back = PayslipStateCodec.decode(PayslipStateCodec.encode(state))

        assertEquals(state, back)
    }

    @Test
    fun idleAndScanningEncodeAsIdle() {
        assertEquals(PayslipUiState.Idle, PayslipStateCodec.decode(PayslipStateCodec.encode(PayslipUiState.Idle)))
        assertEquals(PayslipUiState.Idle, PayslipStateCodec.decode(PayslipStateCodec.encode(PayslipUiState.Scanning)))
    }

    @Test
    fun failedKeepsError() {
        val notSlip = PayslipUiState.Failed(OcrError.NOT_A_PAYSLIP)
        assertEquals(notSlip, PayslipStateCodec.decode(PayslipStateCodec.encode(notSlip)))

        val unreadable = PayslipUiState.Failed(OcrError.UNREADABLE)
        assertEquals(unreadable, PayslipStateCodec.decode(PayslipStateCodec.encode(unreadable)))
    }

    @Test
    fun garbageDecodesToIdle() {
        assertEquals(PayslipUiState.Idle, PayslipStateCodec.decode("not json"))
        assertEquals(PayslipUiState.Idle, PayslipStateCodec.decode(""))
        assertEquals(PayslipUiState.Idle, PayslipStateCodec.decode("{}"))
        assertEquals(PayslipUiState.Idle, PayslipStateCodec.decode("""{"kind":"unknown"}"""))
        assertEquals(PayslipUiState.Idle, PayslipStateCodec.decode("""{"kind":"failed","error":"NOPE"}"""))
    }
}
