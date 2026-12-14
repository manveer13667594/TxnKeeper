package com.manu.txnkeeper

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.entityextraction.Entity
import com.google.mlkit.nl.entityextraction.EntityExtraction
import com.google.mlkit.nl.entityextraction.EntityExtractionParams
import com.google.mlkit.nl.entityextraction.EntityExtractorOptions
import com.google.mlkit.nl.entityextraction.DateTimeEntity
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * DEBUG BUILDS ONLY (called from SmartExtractor). Google's on-device Entity Extraction: finds money and
 * date/time in text, each with its position. The English model (a few MB) is downloaded once, then it
 * works offline. Blocking: call it from a background thread.
 */
internal object KitReader {

    /** Why the last call gave nothing (shown in the debug card). */
    @Volatile var lastError: String? = null
    @Volatile private var ready = false

    private val extractor by lazy {
        EntityExtraction.getClient(EntityExtractorOptions.Builder(EntityExtractorOptions.ENGLISH).build())
    }

    fun read(text: String): KitResult? {
        return try {
            if (!ready) {
                Tasks.await(extractor.downloadModelIfNeeded(), 90, TimeUnit.SECONDS)
                ready = true
            }
            val params = EntityExtractionParams.Builder(text)
                .setEntityTypesFilter(setOf(Entity.TYPE_MONEY, Entity.TYPE_DATE_TIME))
                .build()
            val annotations = Tasks.await(extractor.annotate(params), 15, TimeUnit.SECONDS)
            val money = ArrayList<KitMoney>()
            val dates = ArrayList<KitDate>()
            for (a in annotations) {
                for (e in a.entities) {
                    when (e.type) {
                        Entity.TYPE_MONEY -> e.asMoneyEntity()?.let {
                            money.add(KitMoney(it.unnormalizedCurrency, it.integerPart, it.fractionalPart, a.start, a.end))
                        }
                        Entity.TYPE_DATE_TIME -> e.asDateTimeEntity()?.let {
                            val g = it.dateTimeGranularity
                            dates.add(
                                KitDate(
                                    it.timestampMillis,
                                    hasDay = g >= DateTimeEntity.GRANULARITY_DAY,
                                    hasTime = g >= DateTimeEntity.GRANULARITY_HOUR,
                                    start = a.start, end = a.end
                                )
                            )
                        }
                    }
                }
            }
            lastError = null
            KitMapper.toParsed(money, dates, TimeZone.getDefault().toZoneId())
        } catch (e: Throwable) {
            lastError = if (!ready) "ML Kit model not downloaded yet (needs internet once): ${e.javaClass.simpleName}" else "ML Kit failed: ${e.javaClass.simpleName}"
            null
        }
    }
}
