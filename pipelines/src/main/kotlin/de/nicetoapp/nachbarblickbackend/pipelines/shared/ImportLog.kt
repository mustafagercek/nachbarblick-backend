package de.nicetoapp.nachbarblickbackend.pipelines.shared

import org.slf4j.Logger
import org.slf4j.LoggerFactory

/** Tells the person who started an import what is going on. One line whenever something takes a while */
internal val importLog: Logger = LoggerFactory.getLogger("import")
