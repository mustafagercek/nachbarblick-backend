package de.nicetoapp.nachbarblickbackend.pipelines.shared

/** Geometry in the binary format WKB, with the number of its coordinate system (EPSG) */
class Shape(val wkb: ByteArray, val srid: Int)
