package com.shinibourne.dutchman.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update

/**
 * [store] with a [data] flow that sees every write. DataStore up to 1.2 can drop an update when reading starts while it
 * is being written (b/431787506): the file is right, but the screen shows the old list until the next write. Here every
 * finished write makes the readers read again.
 */
class WatchedStore(private val store: DataStore<Preferences>) : DataStore<Preferences> {
    private val writes = MutableStateFlow(0L)

    @OptIn(ExperimentalCoroutinesApi::class)
    override val data: Flow<Preferences> = writes.flatMapLatest { store.data }.distinctUntilChanged()

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        try {
            store.updateData(transform)
        } finally {
            writes.update { it + 1 }
        }
}
