package de.nicetoapp.nachbarblickbackend.adapters.refining.areas

import de.nicetoapp.nachbarblickbackend.domain.model.AreaShapes
import de.nicetoapp.nachbarblickbackend.domain.model.Areas
import de.nicetoapp.nachbarblickbackend.domain.ports.PipelineStep

/** Where the name goes on the map. The middle of an area can be outside of it, this point never is */
object SetLabelPoints : PipelineStep<Areas> {
    override val name = "label_points"

    override fun refine(data: Areas) = data.copy(
        districts = data.districts.map { it.copy(shapes = withLabelPoint(it.shapes)) },
        municipalities = data.municipalities.map { it.copy(shapes = withLabelPoint(it.shapes)) },
    )

    private fun withLabelPoint(shapes: AreaShapes) = shapes.copy(labelPoint = shapes.boundary.toGeometry().interiorPoint.toShape(shapes.boundary.srid))
}
