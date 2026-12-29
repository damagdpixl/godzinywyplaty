package pl.godzinywyplaty.payslip

import org.json.JSONArray
import org.json.JSONObject

/**
 * Converts [PayslipUiState] to/from a string for `rememberSaveable`, so a rotation keeps the parsed
 * or hand-typed payslip. An in-flight OCR scan cannot resume and decodes as Idle; garbage is Idle.
 */
internal object PayslipStateCodec {

    fun encode(state: PayslipUiState): String = when (state) {
        is PayslipUiState.Idle -> JSONObject().put("kind", "idle").toString()
        is PayslipUiState.Scanning -> JSONObject().put("kind", "idle").toString()
        is PayslipUiState.Failed -> JSONObject().put("kind", "failed").put("error", state.error.name).toString()
        is PayslipUiState.Editing -> {
            val fields = JSONArray()
            state.payslip.fields.forEach { f ->
                fields.put(
                    JSONObject()
                        .put("name", f.name)
                        .put("value", f.value ?: JSONObject.NULL)
                        .put("confidence", f.confidence.toDouble())
                )
            }
            JSONObject()
                .put("kind", "editing")
                .put("rawText", state.payslip.rawText)
                .put("fields", fields)
                .toString()
        }
    }

    fun decode(raw: String): PayslipUiState = runCatching {
        val o = JSONObject(raw)
        when (o.optString("kind")) {
            "editing" -> {
                val fields = ArrayList<Field>()
                val arr = o.optJSONArray("fields")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val f = arr.optJSONObject(i) ?: continue
                        val name = f.optString("name")
                        if (name.isEmpty()) continue
                        fields.add(
                            Field(
                                name = name,
                                value = if (f.isNull("value")) null else f.optString("value"),
                                confidence = f.optDouble("confidence", 0.0).toFloat(),
                            )
                        )
                    }
                }
                PayslipUiState.Editing(ParsedPayslip(fields = fields, rawText = o.optString("rawText")))
            }
            "failed" -> PayslipUiState.Failed(OcrError.valueOf(o.optString("error")))
            "idle" -> PayslipUiState.Idle
            else -> PayslipUiState.Idle
        }
    }.getOrDefault(PayslipUiState.Idle)
}
