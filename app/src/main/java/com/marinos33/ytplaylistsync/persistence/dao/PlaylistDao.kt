package com.marinos33.ytplaylistsync.persistence.dao

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import com.marinos33.ytplaylistsync.persistence.entities.PlaylistEntity

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlist ORDER BY playlist_name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist WHERE id = :playlistId")
    suspend fun loadById(playlistId: Int): PlaylistEntity

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(playlist: PlaylistEntity): Long

    //update playlist lastUpdated where id = playlistId
    @Query("UPDATE playlist SET playlist_last_updated = :lastUpdated WHERE id = :playlistId")
    suspend fun updatePlaylistLastUpdate(playlistId: Int, lastUpdated: String)

    @Delete
    suspend fun delete(playlist: PlaylistEntity): Int
}