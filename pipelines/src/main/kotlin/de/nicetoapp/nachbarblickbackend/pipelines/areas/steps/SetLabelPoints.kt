package de.nicetoapp.nachbarblickbackend.pipelines.areas.steps

import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.AreaShapes
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.Areas
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineStep
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect

/** Where the name goes on the map. The middle of an area can be outside of it, this point never is */
object SetLabelPoints : PipelineStep<Areas> {
    override val name = "label_points"

    override fun refine(data: Areas, report: PipelineReport) = data.copy(
        districts = data.districts.map { it.copy(shapes = withLabelPoint(it.shapes)) },
        municipalities = data.municipalities.map { it.copy(shapes = withLabelPoint(it.shapes)) },
    )

    override fun check(before: Areas, after: Areas, effect: StepEffect) {
        val all = after.districts.map { it.name to it.shapes } + after.municipalities.map { it.name to it.shapes }
        val outside = all.filterNot { (_, shapes) -> shapes.boundary.toGeometry().covers(shapes.labelPoint!!.toGeometry()) }.map { it.first }
        effect.show("${all.size} points, ${outside.size} outside of their area")
        if (outside.isNotEmpty()) effect.warn("${outside.size} points are outside of their area, e.g. ${outside.take(3).joinToString()}")
    }

    private fun withLabelPoint(shapes: AreaShapes) = shapes.copy(labelPoint = shapes.boundary.toGeometry().interiorPoint.toShape(shapes.boundary.srid))
}
