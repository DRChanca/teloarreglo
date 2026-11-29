package es.teloarreglo.avelino

import androidx.annotation.StringRes
import es.teloarreglo.R

/** Tipos de problema (#104), in the order of `private.problem_types()`; a test keeps both lists in step. */
val PROBLEM_TYPES: List<String> = listOf(
    "plumbing.leak",
    "plumbing.toilet",
    "plumbing.water_heater",
    "plumbing.drain",
    "electrical.fault",
    "electrical.lighting",
    "electrical.panel",
    "carpentry.doors",
    "carpentry.furniture",
    "carpentry.wood_floor",
    "painting.rooms",
    "painting.damp",
    "painting.textured_walls",
    "painting.varnish",
    "masonry.bathroom",
    "masonry.tiles",
    "masonry.cracks",
    "masonry.small_works",
    "general.assembly",
    "general.blinds",
    "general.sealing",
    "cleaning.post_construction",
    "cleaning.windows",
    "cleaning.deep",
    "cleaning.upholstery",
)

/** Label of a tipo de problema; null for a code this version of the app does not know. */
@StringRes
fun problemTypeLabel(code: String?): Int? = when (code) {
    "plumbing.leak" -> R.string.problem_type_plumbing_leak
    "plumbing.toilet" -> R.string.problem_type_plumbing_toilet
    "plumbing.water_heater" -> R.string.problem_type_plumbing_water_heater
    "plumbing.drain" -> R.string.problem_type_plumbing_drain
    "electrical.fault" -> R.string.problem_type_electrical_fault
    "electrical.lighting" -> R.string.problem_type_electrical_lighting
    "electrical.panel" -> R.string.problem_type_electrical_panel
    "carpentry.doors" -> R.string.problem_type_carpentry_doors
    "carpentry.furniture" -> R.string.problem_type_carpentry_furniture
    "carpentry.wood_floor" -> R.string.problem_type_carpentry_wood_floor
    "painting.rooms" -> R.string.problem_type_painting_rooms
    "painting.damp" -> R.string.problem_type_painting_damp
    "painting.textured_walls" -> R.string.problem_type_painting_textured_walls
    "painting.varnish" -> R.string.problem_type_painting_varnish
    "masonry.bathroom" -> R.string.problem_type_masonry_bathroom
    "masonry.tiles" -> R.string.problem_type_masonry_tiles
    "masonry.cracks" -> R.string.problem_type_masonry_cracks
    "masonry.small_works" -> R.string.problem_type_masonry_small_works
    "general.assembly" -> R.string.problem_type_general_assembly
    "general.blinds" -> R.string.problem_type_general_blinds
    "general.sealing" -> R.string.problem_type_general_sealing
    "cleaning.post_construction" -> R.string.problem_type_cleaning_post_construction
    "cleaning.windows" -> R.string.problem_type_cleaning_windows
    "cleaning.deep" -> R.string.problem_type_cleaning_deep
    "cleaning.upholstery" -> R.string.problem_type_cleaning_upholstery
    else -> null
}
