package com.expressive.files.data

import java.net.URLEncoder

internal object Support {
    const val entryTitle = "Support AeroFiles"
    const val entrySubtitle = "Share the app or leave a tip"
    const val repository = "https://github.com/abhinaykuma/aerofiles"
    const val release = "$repository/releases/latest"
    const val shareText = "Try AeroFiles, a free, open-source Android file manager with PDF tools, an encrypted Vault and Wi-Fi transfers. Download Full or FOSS here\n$release"
    const val sponsors = "https://github.com/sponsors/abhinaykuma"
    const val coffee = "https://buymeacoffee.com/abhinaykumh"
    const val upiId = "vivekme9099-1@okaxis"
    const val payee = "Abhinay kumar"

    private val address = Regex("[a-zA-Z0-9._-]+@[a-zA-Z0-9.-]+")
    private val rupees = Regex("""[0-9]{1,6}(?:\.[0-9]{1,2})?""")
    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    fun upiLink(id: String, name: String, amount: String): String? {
        if (!address.matches(id) || name.isBlank() || !rupees.matches(amount)) return null
        val value = amount.toBigDecimal().setScale(2)
        if (value.signum() <= 0) return null
        return "upi://pay?pa=${encode(id)}&pn=${encode(name)}&am=$value&cu=INR&tn=AeroFiles"
    }
}
