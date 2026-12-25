package de.nicetoapp.nachbarblickbackend.pipelines.shared

/** Has no entries. [counts]: what it says about its tables. [empty]: tables without rows */
internal class FakeRaw(private val counts: Map<String, Int> = emptyMap(), private val empty: Set<String> = emptySet()) : RawStore {
    override fun hasRows(table: String) = table !in empty
    override fun count(table: String) = counts.getValue(table)
    override fun save(extract: RawExtract, table: String, fresh: Boolean) = ImportResult(extract.records.size, 0, 0)
    override fun read(table: String) = emptyList<RawRecord>()
}
