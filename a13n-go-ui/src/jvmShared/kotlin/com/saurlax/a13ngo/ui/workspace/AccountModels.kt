package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.resources.*
import java.text.DateFormat
import java.util.Date
import org.json.JSONArray
import org.json.JSONObject

internal data class AccountProvider(
    val id: String,
    val label: String,
    val methods: List<String>,
    val managed: Boolean,
    val sources: Boolean,
    val discovery: Boolean,
)

internal fun JSONObject.accountProvider(): AccountProvider? {
    val account = optJSONObject("account") ?: return null
    val methods = account.getJSONArray("login_methods")
    return AccountProvider(account.getString("provider"), account.getString("label"),
        List(methods.length()) { methods.getString(it) }, account.optBoolean("managed_accounts"),
        account.optBoolean("source_selection"), account.optBoolean("model_discovery"))
}

internal data class SubscriptionAccountRow(val id: String, val provider: String, val name: String,
    val enabled: Boolean, val usable: Boolean, val usage: String?)

internal data class AccountSource(val source: String, val accountId: String, val label: String, val selected: Boolean)

internal fun JSONArray.accountSources() = List(length()) { index ->
    val item = getJSONObject(index)
    val selection = item.getJSONObject("selection")
    AccountSource(selection.getString("source"), selection.getString("account_id"), item.getString("label"), item.getBoolean("selected"))
}

internal fun JSONObject.subscriptionRows(): List<SubscriptionAccountRow> {
    val rows = getJSONArray("accounts")
    return List(rows.length()) { index ->
        val item = rows.getJSONObject(index)
        val account = item.getJSONObject("account")
        SubscriptionAccountRow(account.getString("id"), account.getString("provider"), account.getString("name"),
            account.getBoolean("enabled"), item.getJSONObject("authentication").getBoolean("usable"),
            item.getJSONObject("usage").optJSONObject("usage")?.let(::usageText))
    }
}

private fun usageText(value: JSONObject): String? {
    val limits = value.optJSONObject("rate_limit")
    val parts = buildList {
        if (!value.isNull("plan_type")) add(value.getString("plan_type"))
        val config = value.optJSONObject("config")
        if (config != null && !config.isNull("credit_usage_percent")) add("${config.getDouble("credit_usage_percent")}%")
        for (name in listOf("primary_window", "secondary_window")) {
            val window = limits?.optJSONObject(name) ?: continue
            val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(window.getLong("reset_at") * 1000))
            add("${window.getDouble("used_percent")}% · $date")
        }
    }
    return parts.joinToString("\n").ifEmpty { null }
}
