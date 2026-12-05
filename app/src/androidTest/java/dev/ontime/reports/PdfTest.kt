package dev.ontime.reports

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import dev.ontime.data.Profile
import java.time.LocalDate
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTest {
    @Test fun monthlyPdfCanBeOpenedByAndroid() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File.createTempFile("monthly-", ".pdf",ctx.cacheDir)
        try {
            val start=LocalDate.of(2026,11,1)
            val ledger=Ledger(emptyList(),Profile(designation = "Electrical Engineering Trainee ".repeat(35)),emptyList(),emptyList(),emptyList(),emptyMap())
            file.outputStream().use { writePdf(PeriodReport(ledger,start,start.plusDays(29),start.plusDays(29)),it) }
            PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)).use {
                assertTrue(it.pageCount>=5)
            }
        } finally { file.delete() }
    }
}
