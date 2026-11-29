package es.teloarreglo.avelino

import es.teloarreglo.responseBandLabel

/** One line of why Avelino recommends a profile (#101); the screen words each one in the app's language. */
sealed interface MotiveLine {
    /** «Ha hecho N trabajos de {tipo} con Teloarreglo» (Experiencia en el problema). */
    data class Experience(val count: Int, val problemType: String) : MotiveLine
    data class Rating(val rating: Double, val reviewCount: Int) : MotiveLine
    /** «Aún sin reseñas». */
    data object NoReviews : MotiveLine
    data class Distance(val bandM: Int) : MotiveLine
    /** «No suele trabajar en {concejo}». */
    data class OutOfZone(val concejo: String) : MotiveLine
    data class ResponseTime(val band: String) : MotiveLine
}

/**
 * The motive of a recommended card, built by the app from the server's data (#109): experience in the tipo de problema
 * (only with some and a type the app can name), rating and reviews or none yet, distance, out of the zone of the
 * client's [concejo], and response time. No «Destacado» and no score.
 */
fun motiveLines(card: AvelinoRecommended, problemType: String?, concejo: String?): List<MotiveLine> = buildList {
    if (card.experience > 0 && problemType != null && problemTypeLabel(problemType) != null) {
        add(MotiveLine.Experience(card.experience, problemType))
    }
    add(if (card.reviewCount > 0 && card.rating != null) MotiveLine.Rating(card.rating, card.reviewCount) else MotiveLine.NoReviews)
    card.distanceBandM?.let { add(MotiveLine.Distance(it)) }
    if (!card.inZone && concejo != null) add(MotiveLine.OutOfZone(concejo))
    card.responseBand?.takeIf { responseBandLabel(it) != null }?.let { add(MotiveLine.ResponseTime(it)) }
}
