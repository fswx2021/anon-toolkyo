package com.shengjian.player;

import android.app.Application;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class LegacyMangaSearchTest {
    private static final String EXPORTED_TITLE_FILTER =
            "@js:java.fns.diableList=java.fns.diableList||JSON.parse(java.ajax("
                    + "'https://gentle.coding.net/p/ppcat/d/ppcat/git/raw/master/disable.json'));"
                    + "java.fns.diableList.indexOf((result||'').replace(/\\n/g,'').trim())==-1?result:''";

    private static final String EXPORTED_RESULTS = """
            {{
            var json=JSON.parse(result);
            var out='$.data.list.*|$.data.*';
            if(json.data.list&&json.data.list.length==0){
            out=undefined;
            }
            out
            }}""";

    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void searchesAndLoadsTocWithTheSavedLegacyJsonPostRule() throws Exception {
        ReaderHttpFixture server = new ReaderHttpFixture();
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<ReaderHttpFixture.Request> searchRequest = new AtomicReference<>();
        AtomicReference<ReaderHttpFixture.Request> detailRequest = new AtomicReference<>();
        server.on("/search", request -> {
            searchRequest.set(request);
            String data = switch (requests.getAndIncrement()) {
                case 0 -> "{\"list\":[{\"org_title\":\"雨巷\",\"id\":42}]}";
                case 1 -> "{\"list\":[],\"page\":{\"title\":\"分页\",\"id\":999}}";
                default -> "[{\"title\":\"旧版返回\",\"season_id\":42}]";
            };
            return new ReaderHttpFixture.Response("{\"data\":" + data + "}", "application/json");
        });
        server.on("/detail", request -> {
            detailRequest.set(request);
            return new ReaderHttpFixture.Response("{\"data\":{\"ep_list\":[{\"title\":\"第一话\",\"url\":\"/episode-1\"}]}}",
                    "application/json");
        });
        server.start();
        try {
            String base = server.base();
            var catalog = folder.getRoot().toPath().resolve("saved-comic-sources.json").toFile();
            var sources = new ReaderSources(catalog, null);
            JSONObject export = new JSONObject().put("bookSourceName", "旧漫画规则测试")
                    .put("bookSourceUrl", base).put("bookSourceType", "漫画")
                    .put("ruleSearchUrl", "/search@{\"keyword\":\"searchKey\",\"page\":searchPage-1}"
                            + "@Header:{\"X-Rule\":\"legacy\"}@PostJson")
                    .put("ruleSearchList", EXPORTED_RESULTS)
                    .put("ruleSearchName", "$.org_title|$.title@put:{pid:$.id|$.season_id}" + EXPORTED_TITLE_FILTER)
                    .put("ruleSearchNoteUrl", "$.id|$.season_id@js:'/detail@{\"comic_id\":'+result+'}@PostJson'")
                    .put("ruleChapterList", "$.data.ep_list.*").put("ruleChapterName", "$.title")
                    .put("ruleContentUrl", "$.url");
            sources.importText(new JSONArray().put(export).toString(), ReaderSources.COMIC);
            var saved = new ReaderSources(catalog, null).list(ReaderSources.COMIC).get(0);
            assertTrue(saved.definition.optBoolean("_yiciyuan"));

            String keyword = "雨\"巷\\雪";
            List<ReaderEngine.Book> books = ReaderEngine.search(saved, keyword, 3);
            assertEquals(1, books.size());
            assertEquals("雨巷", books.get(0).title);
            assertEquals("POST", searchRequest.get().method());
            assertTrue(searchRequest.get().header("Content-Type").startsWith("application/json"));
            assertEquals("legacy", searchRequest.get().header("X-Rule"));
            JSONObject requestBody = new JSONObject(searchRequest.get().body());
            assertEquals(keyword, requestBody.getString("keyword"));
            assertEquals(2, requestBody.getInt("page"));

            List<ReaderEngine.Chapter> chapters = ReaderEngine.chapters(books.get(0));
            assertEquals(1, chapters.size());
            assertEquals("第一话", chapters.get(0).title);
            assertEquals("POST", detailRequest.get().method());
            assertEquals(42, new JSONObject(detailRequest.get().body()).getInt("comic_id"));
            assertEquals(List.of(), ReaderEngine.search(saved, keyword, 4));
            assertEquals("旧版返回", ReaderEngine.search(saved, keyword, 5).get(0).title);
        } finally {
            server.close();
        }
    }

    @Test public void compatibilityPreservesUnrelatedTitleScriptsAndEmbeddedPostMarkers() {
        String selector = "tag.h3@text";
        assertEquals(selector, PpcatRules.legacySearchTitle(selector + EXPORTED_TITLE_FILTER, false));
        String otherScript = selector + EXPORTED_TITLE_FILTER.replace("gentle.coding.net", "example.org");
        assertEquals(otherScript, PpcatRules.legacySearchTitle(otherScript, false));
        assertTrue(PpcatRules.hasJsonPostModifier("/search@{\"k\":\"a@b\"}@PostJson"));
        assertFalse(PpcatRules.hasJsonPostModifier("/search@{\"k\":\"@PostJson\"}"));
    }

}
