/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.usecase

import com.arslandaim.playtube.domain.model.DurationFilter
import com.arslandaim.playtube.domain.model.PaginatedList
import com.arslandaim.playtube.domain.model.SearchItem
import com.arslandaim.playtube.domain.model.SearchSort
import com.arslandaim.playtube.domain.model.SearchTypeFilter
import com.arslandaim.playtube.domain.model.UploadDateFilter
import com.arslandaim.playtube.domain.repository.SearchRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.Page

class SearchVideosUseCaseTest {

    private class FakeSearchRepository : SearchRepository {
        var lastTypePassed: SearchTypeFilter? = null

        override suspend fun search(
            query: String,
            sort: SearchSort,
            uploadDate: UploadDateFilter,
            duration: DurationFilter,
            type: SearchTypeFilter
        ): PaginatedList<SearchItem> {
            lastTypePassed = type
            return PaginatedList(emptyList(), null)
        }

        override suspend fun fetchNextPage(
            query: String,
            sort: SearchSort,
            uploadDate: UploadDateFilter,
            duration: DurationFilter,
            type: SearchTypeFilter,
            page: Page
        ): PaginatedList<SearchItem> {
            lastTypePassed = type
            return PaginatedList(emptyList(), null)
        }

        override suspend fun getSearchSuggestions(query: String): List<String> = emptyList()
    }

    @Test
    fun `invoke passes SearchTypeFilter correctly to repository`() = runBlocking {
        val repo = FakeSearchRepository()
        val useCase = SearchVideosUseCase(repo)

        val result = useCase("test query", type = SearchTypeFilter.PLAYLISTS)

        assertTrue(result.isSuccess)
        assertEquals(SearchTypeFilter.PLAYLISTS, repo.lastTypePassed)
    }

    @Test
    fun `default SearchTypeFilter is ALL`() = runBlocking {
        val repo = FakeSearchRepository()
        val useCase = SearchVideosUseCase(repo)

        val result = useCase("test query")

        assertTrue(result.isSuccess)
        assertEquals(SearchTypeFilter.ALL, repo.lastTypePassed)
    }
}
