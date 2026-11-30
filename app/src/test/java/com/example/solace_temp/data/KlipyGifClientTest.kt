package com.example.solace_temp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KlipyGifClientTest {

    @Test
    fun parseGifsResponse_filtersOutAdsAndExtractsUrlsAndMetadata() {
        val json = """
            {
              "result": true,
              "data": {
                "data": [
                  {
                    "id": 101,
                    "slug": "cozy-campfire",
                    "title": "Cozy Campfire",
                    "type": "gif",
                    "file": {
                      "sm": {
                        "gif": {
                          "url": "https://cdn.klipy.com/sm/campfire.gif",
                          "width": 220,
                          "height": 165
                        }
                      },
                      "hd": {
                        "gif": {
                          "url": "https://cdn.klipy.com/hd/campfire.gif",
                          "width": 480,
                          "height": 360
                        }
                      }
                    }
                  },
                  {
                    "id": 999,
                    "slug": "sponsored-ad",
                    "title": "Sponsored Ad",
                    "type": "ad",
                    "file": {
                      "sm": {
                        "gif": {
                          "url": "https://ads.klipy.com/ad.gif",
                          "width": 300,
                          "height": 250
                        }
                      }
                    }
                  },
                  {
                    "id": 102,
                    "slug": "mountain-sunrise",
                    "title": "",
                    "type": "AD",
                    "file": {
                      "md": {
                        "gif": {
                          "url": "https://ads.klipy.com/ad2.gif",
                          "width": 300,
                          "height": 200
                        }
                      }
                    }
                  },
                  {
                    "slug": "forest-tent",
                    "title": "",
                    "type": "gif",
                    "file": {
                      "xs": {
                        "url": "https://cdn.klipy.com/xs/tent.gif",
                        "width": 120,
                        "height": 90
                      },
                      "md": {
                        "url": "https://cdn.klipy.com/md/tent.gif",
                        "width": 320,
                        "height": 240
                      }
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val items = KlipyGifClient.parseGifsResponse(json)

        assertEquals(2, items.size)

        val first = items[0]
        assertEquals("101", first.id)
        assertEquals("Cozy Campfire", first.title)
        assertEquals("https://cdn.klipy.com/sm/campfire.gif", first.previewUrl)
        assertEquals("https://cdn.klipy.com/hd/campfire.gif", first.fullUrl)
        assertEquals(480, first.width)
        assertEquals(360, first.height)

        val second = items[1]
        assertEquals("forest-tent", second.id)
        assertEquals("forest-tent", second.title)
        assertEquals("https://cdn.klipy.com/xs/tent.gif", second.previewUrl)
        assertEquals("https://cdn.klipy.com/md/tent.gif", second.fullUrl)
        assertEquals(320, second.width)
        assertEquals(240, second.height)
    }

    @Test
    fun parseGifsResponse_handlesFlatArrayFallbacksAndInvalidEntries() {
        val json = """
            {
              "data": [
                {
                  "id": "no-file",
                  "type": "gif"
                },
                {
                  "id": "blank-url",
                  "type": "gif",
                  "file": {
                    "sm": { "gif": { "url": "   " } }
                  }
                },
                {
                  "id": "only-sm",
                  "title": "Only Small",
                  "type": "gif",
                  "file": {
                    "sm": {
                      "gif": {
                        "url": "https://cdn.klipy.com/sm/only-sm.gif"
                      }
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val items = KlipyGifClient.parseGifsResponse(json)

        assertEquals(1, items.size)
        val item = items.single()
        assertEquals("only-sm", item.id)
        assertEquals("Only Small", item.title)
        assertEquals("https://cdn.klipy.com/sm/only-sm.gif", item.previewUrl)
        assertEquals("https://cdn.klipy.com/sm/only-sm.gif", item.fullUrl)
        assertEquals(200, item.width)
        assertEquals(200, item.height)
    }

    @Test
    fun parseGifsResponse_returnsEmptyListForBlankOrMissingData() {
        assertTrue(KlipyGifClient.parseGifsResponse("").isEmpty())
        assertTrue(KlipyGifClient.parseGifsResponse("   ").isEmpty())
        assertTrue(KlipyGifClient.parseGifsResponse("{}").isEmpty())
    }
}
