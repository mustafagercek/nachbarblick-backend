package de.nicetoapp.nachbarblickbackend.adapters

import de.nicetoapp.nachbarblickbackend.adapters.quality.QualityHistoryFile
import de.nicetoapp.nachbarblickbackend.domain.model.QualityKey
import de.nicetoapp.nachbarblickbackend.domain.model.QualityValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class QualityHistoryFileTest {
    @Test
    fun `keeps all values and knows the latest`(@TempDir folder: Path) {
        val file = folder.resolve("history.csv")
        val history = QualityHistoryFile(file, "abc")
        assertEquals(emptyMap<QualityKey, QualityValue>(), history.latest())
        val name = QualityKey("amenities", "bakery", "name")
        val type = QualityKey("schools", "", "school_types")
        history.add(listOf(QualityValue(name, 5, 1), QualityValue(type, 9, 9)))
        history.add(listOf(QualityValue(name, 5, 3)))
        assertEquals(mapOf(name to QualityValue(name, 5, 3), type to QualityValue(type, 9, 9)), history.latest())
        assertEquals(4, Files.readAllLines(file).size)
    }
}
