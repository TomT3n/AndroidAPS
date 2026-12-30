package app.aaps.webui

/** What the page says about a finger prick that goes to the sensor. The driver decides everything; these are only its words. */
object SensorCalibration {

    /** What the sensor itself takes. */
    val RANGE = 2.3..22.2

    /** Why it cannot be sent now, or null when it can. */
    fun refusal(name: String?): String? = when (name) {
        null                -> null
        "NOT_READY"         -> "Sensoren varmer opp eller har stoppet."
        "NO_RECENT_READING" -> "Ingen verdi fra sensoren de siste 10 minuttene. Vent på neste."
        "RATE_UNKNOWN"      -> "Sensoren har ikke sendt noen pil. Vent på neste verdi."
        "CHANGING_TOO_FAST" -> "Blodsukkeret endrer seg for raskt. Vent til det er stabilt."
        else                -> "Sensoren kan ikke kalibreres nå."
    }

    fun answer(name: String?): String? = when (name) {
        null          -> null
        "WAITING"     -> "Venter på neste kontakt med sensoren"
        "WORKING"     -> "Tatt imot. Sensoren jobber den inn"
        "ACCEPTED"    -> "Tatt imot av sensoren"
        "REFUSED"     -> "Avvist av sensoren. Verdiene er ikke endret"
        "ASKING"      -> "Uklart svar. Appen spør sensoren igjen. Ikke send på nytt"
        "NOT_ARRIVED" -> "Kom ikke frem. Du kan sende på nytt"
        "NOT_SENT"    -> "Ble ikke sendt. Du kan sende på nytt"
        else          -> "Uklart svar. Ikke send på nytt. Mål igjen innen en time før du stoler på verdien"
    }
}
