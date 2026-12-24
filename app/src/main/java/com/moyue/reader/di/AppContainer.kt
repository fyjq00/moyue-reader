package com.moyue.reader.di

import android.content.Context
import com.moyue.reader.core.chinese.ChineseConverter
import com.moyue.reader.core.chinese.OpenCcChineseConverter
import com.moyue.reader.core.parser.BookParser
import com.moyue.reader.core.parser.CompositeBookParser
import com.moyue.reader.core.search.BookSearchEngine
import com.moyue.reader.core.search.DefaultBookSearchEngine
import com.moyue.reader.data.SampleBooksImporter
import com.moyue.reader.data.local.MoYueDatabase
import com.moyue.reader.data.local.ReaderPreferencesStore
import com.moyue.reader.data.repository.BookRepositoryImpl
import com.moyue.reader.domain.repository.BookRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: MoYueDatabase by lazy {
        MoYueDatabase.getInstance(appContext)
    }

    val preferencesStore: ReaderPreferencesStore by lazy {
        ReaderPreferencesStore(appContext)
    }

    val chineseConverter: ChineseConverter = OpenCcChineseConverter.instance

    val bookParser: BookParser by lazy {
        CompositeBookParser()
    }

    val searchEngine: BookSearchEngine by lazy {
        DefaultBookSearchEngine(chineseConverter)
    }

    val bookRepository: BookRepository by lazy {
        BookRepositoryImpl(
            context = appContext,
            database = database,
            bookParser = bookParser,
            searchEngine = searchEngine,
        )
    }

    val sampleBooksImporter: SampleBooksImporter by lazy {
        SampleBooksImporter(
            context = appContext,
            bookRepository = bookRepository,
            chineseConverter = chineseConverter,
        )
    }
}
