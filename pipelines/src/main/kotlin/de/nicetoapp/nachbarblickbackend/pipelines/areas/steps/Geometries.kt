package de.nicetoapp.nachbarblickbackend.pipelines.areas.steps

import de.nicetoapp.nachbarblickbackend.pipelines.shared.Shape
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.io.WKBReader
import org.locationtech.jts.io.WKBWriter

internal fun Shape.toGeometry(): Geometry = WKBReader().read(wkb)

internal fun Geometry.toShape(srid: Int): Shape {
    check(!isEmpty) { "Empty geometry" }
    return Shape(WKBWriter().write(this), srid)
}
