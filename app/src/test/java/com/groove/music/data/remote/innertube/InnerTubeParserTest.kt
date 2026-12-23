package com.groove.music.data.remote.innertube

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InnerTubeParserTest {

    private val parser = InnerTubeParser()
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `parses search suggestions from InnerTube JSON`() {
        val raw = """
        {
          "contents": [
            {
              "searchSuggestionsSectionRenderer": {
                "contents": [
                  {
                    "searchSuggestionRenderer": {
                      "suggestion": { "runs": [{"text": "blinding "}, {"text": "lights"}] },
                      "navigationEndpoint": { "searchEndpoint": { "query": "blinding lights" } }
                    }
                  }
                ]
              }
            }
          ]
        }
        """.trimIndent()

        val suggestions = parser.parseSearchSuggestions(json.parseToJsonElement(raw) as JsonObject)
        assertEquals(1, suggestions.size)
        assertEquals("blinding lights", suggestions.first().query)
    }

    @Test
    fun `parses Up Next queue and radio playlistId`() {
        val raw = """
        {
          "contents": {
            "singleColumnMusicWatchNextResultsRenderer": {
              "tabbedRenderer": {
                "watchNextTabbedResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "content": {
                          "musicQueueRenderer": {
                            "content": {
                              "playlistPanelRenderer": {
                                "playlistId": "RDAMVM4NRXx6U8ABQ",
                                "contents": [
                                  {
                                    "playlistPanelVideoRenderer": {
                                      "videoId": "4NRXx6U8ABQ",
                                      "title": { "runs": [{"text": "Blinding Lights"}] },
                                      "longBylineText": { "runs": [{"text": "The Weeknd"}, {"text": " • "}, {"text": "After Hours"}] },
                                      "lengthText": { "runs": [{"text": "3:20"}] },
                                      "thumbnail": { "thumbnails": [{"url": "https://lh3.googleusercontent.com/art=w120-h120", "width": 120, "height": 120}] }
                                    }
                                  },
                                  {
                                    "playlistPanelVideoRenderer": {
                                      "videoId": "XXYlFuWEuKI",
                                      "title": { "runs": [{"text": "Save Your Tears"}] },
                                      "shortBylineText": { "runs": [{"text": "The Weeknd"}] },
                                      "lengthText": { "runs": [{"text": "3:35"}] }
                                    }
                                  }
                                ]
                              }
                            }
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
          }
        }
        """.trimIndent()

        val queue = parser.parseUpNextQueue(json.parseToJsonElement(raw) as JsonObject)
        assertEquals("RDAMVM4NRXx6U8ABQ", queue.radioPlaylistId)
        assertEquals(2, queue.tracks.size)
        assertEquals("Blinding Lights", queue.tracks[0].title)
        assertEquals(200_000L, queue.tracks[0].durationMs)
        assertTrue(queue.tracks[0].artworkUrl?.contains("w544-h544") == true)
    }

    @Test
    fun `parses search result card shelf and music shelf`() {
        val raw = """
        {
          "contents": {
            "tabbedSearchResultsRenderer": {
              "tabs": [
                {
                  "tabRenderer": {
                    "content": {
                      "sectionListRenderer": {
                        "contents": [
                          {
                            "musicCardShelfRenderer": {
                              "title": { "runs": [{"text": "Daft Punk"}] },
                              "subtitle": { "runs": [{"text": "Artist"}, {"text": " • "}, {"text": "5M monthly listeners"}] },
                              "onTap": { "browseEndpoint": { "browseId": "UC_daft" } }
                            }
                          },
                          {
                            "itemSectionRenderer": {
                              "contents": [
                                {
                                  "musicShelfRenderer": {
                                    "title": { "runs": [{"text": "Songs"}] },
                                    "contents": [
                                      {
                                        "musicResponsiveListItemRenderer": {
                                          "playlistItemData": { "videoId": "5NV6Rdv1a3I" },
                                          "flexColumns": [
                                            { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{"text": "Get Lucky"}] } } },
                                            { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{"text": "Daft Punk"}, {"text": " • "}, {"text": "Random Access Memories"}, {"text": " • "}, {"text": "4:08"}] } } }
                                          ]
                                        }
                                      }
                                    ]
                                  }
                                }
                              ]
                            }
                          }
                        ]
                      }
                    }
                  }
                }
              ]
            }
          }
        }
        """.trimIndent()

        val res = parser.parseSearchResult("daft punk", json.parseToJsonElement(raw) as JsonObject)
        assertNotNull(res.topResult)
        assertEquals(1, res.tracks.size)
        assertEquals("Get Lucky", res.tracks[0].title)
        assertEquals("Daft Punk", res.tracks[0].artist)
        assertEquals(248_000L, res.tracks[0].durationMs)
    }
}
