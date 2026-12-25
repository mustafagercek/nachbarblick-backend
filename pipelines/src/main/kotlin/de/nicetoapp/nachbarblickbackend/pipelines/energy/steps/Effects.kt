package de.nicetoapp.nachbarblickbackend.pipelines.energy.steps

import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisterExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect
import java.util.Locale

/** For steps that leave out plants */
internal fun StepEffect.leftOut(before: RegisterExtract<*>, after: RegisterExtract<*>, maxPercent: Double) {
    val (all, gone) = before.plants.size to before.plants.size - after.plants.size
    show("$gone of $all plants left out (${percent(gone, all)})")
    if (gone > all * maxPercent / 100) warn("more than $maxPercent % of the plants left out")
}

internal fun percent(part: Int, all: Int): String = if (all == 0) "0 %" else String.format(Locale.ROOT, "%.1f %%", 100.0 * part / all)
