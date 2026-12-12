package com.forensim.app.core.export

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.forensim.app.core.network.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Download as Excel": returns a function that takes a file name (".xlsx" is added), asks the user
 * where to save it, then builds the workbook with [build] (which may load data first) and writes it.
 * [onResult] gets a sentence to show: [success] or why it failed. A failed export removes the empty
 * file it created, so no broken spreadsheet is left behind.
 */
@Composable
fun rememberExcelDownload(
    success: String,
    onResult: (String) -> Unit,
    onStart: () -> Unit = {},
    build: suspend () -> XlsxWorkbook,
): (fileName: String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentBuild by rememberUpdatedState(build)
    val currentResult by rememberUpdatedState(onResult)
    val currentStart by rememberUpdatedState(onStart)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XlsxWorkbook.MIME)) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        currentStart()
        scope.launch {
            val message = try {
                val book = currentBuild()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { book.writeTo(it) } ?: error("The file couldn't be opened.")
                }
                success
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) }
                when {
                    e is ApiException && e.isNetwork -> "You're offline, so the file couldn't be prepared. Connect and try again."
                    e is ApiException -> "Couldn't prepare the file: ${e.message}"
                    else -> "Couldn't save the file. Check there is free space and try again."
                }
            }
            currentResult(message)
        }
    }
    return { name -> launcher.launch(XlsxWorkbook.fileName(name)) }
}
