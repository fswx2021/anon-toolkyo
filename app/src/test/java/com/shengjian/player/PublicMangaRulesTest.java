package com.shengjian.player;

import android.app.Application;

import java.io.File;
import java.util.List;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class PublicMangaRulesTest {
    private static final String MOBILE = "https://m.kuaikanmanhua.com";
    private static final String SEARCH_PATH = "/search/mini/topic/title_and_author?page={{page}}&size=24&q={{key}}";

    @Rule public final TemporaryFolder files = new TemporaryFolder();

    @Test public void upgradesBothSavedKuaikanVariantsAndReadsPublicChapterImages() throws Exception {
        ReaderHttpFixture server = new ReaderHttpFixture();
        serve(server, "/topic", """
                <meta name=description content=作品简介>
                <div class=base-info><p class=title>测试漫画</p><div class=authors><div>测试作者</div></div></div>
                <script>window.__NUXT__=(function(){return {data:[{comicList:[{id:9,title:'第一话'}]}]}})();</script>
                """);
        serve(server, "/mobile/comics/9/", """
                <img src=/advertisement.jpg>
                <div class=ComicPics><img data-src='/page.webp?a=1&amp;b=2'></div>
                """);
        server.start();
        try {
            String host = server.base();
            for (boolean mobile : new boolean[]{false, true}) {
                String url = mobile ? "http://m.kuaikanmanhua.com" : MOBILE + "/";
                String chapterList = mobile ? "<js>JSON.stringify(__NUXT__)</js>\n$.data[*].comicList[*]"
                        : "<js>java.setContent(cache.get('kkmh'))</js>";
                var source = source(mobile ? "快看漫画M" : "🎨快看漫画", url,
                        (mobile ? url : "") + SEARCH_PATH, chapterList, "$.title", "$.id",
                        mobile ? "class.ComicPics@img@html" : "img@data-src");
                assertEquals(ReaderSources.COMIC + ":" + url, source.id);
                assertEquals(MOBILE + SEARCH_PATH, source.searchUrl);

                var book = ReaderEngine.details(new ReaderEngine.Book(source, "旧标题", "", "", "", host + "/topic", ""));
                assertEquals("测试漫画", book.title);
                assertEquals("测试作者", book.author);
                var chapters = ReaderEngine.chapters(book);
                assertEquals(List.of("第一话"), chapters.stream().map(chapter -> chapter.title).toList());
                assertEquals(host + "/mobile/comics/9/", chapters.get(0).url);
                assertEquals(List.of(host + "/page.webp?a=1&b=2"), ReaderEngine.open(chapters.get(0)).images);
            }
        } finally {
            server.close();
        }
    }

    @Test public void usesOnlyThePrintedTencentChapterName() throws Exception {
        ReaderHttpFixture server = new ReaderHttpFixture();
        serve(server, "/topic", """
                <ul class='chapter-wrap-list normal'><li>
                    <a href=/chapter/2 class=chapter-link><span class=comic-title>第一话</span><span>预告标签</span></a>
                </li></ul>
                """);
        server.start();
        try {
            String host = server.base();
            var source = source("㊣✐ 腾讯漫画  #一程", "https://m.ac.qq.com#♤yc", "/search/result?word={{key}}",
                    "@css:.chapter-wrap-list.normal>li",
                    "tag.a@class&&tag.a@text@js:result.replace(/chapter-link/g,'')", "tag.a@href", "img@src");
            var chapters = ReaderEngine.chapters(new ReaderEngine.Book(source, "测试漫画", "", "", "", host + "/topic", ""));
            assertEquals(List.of("第一话"), chapters.stream().map(chapter -> chapter.title).toList());
            assertEquals(host + "/chapter/2", chapters.get(0).url);
        } finally {
            server.close();
        }
    }

    @Test public void readsBothPublicBaoziChapterGroupsInDocumentOrder() throws Exception {
        ReaderHttpFixture server = new ReaderHttpFixture();
        serve(server, "/topic", """
                <div class=supporting-text><span><a href=/chapter/99>最新</a></span></div>
                <div id=chapter-items><a class=comics-chapters__item href='/chapter/1?x=1&amp;y=2'>第一话</a></div>
                <div id=chapters_other_list><a class=comics-chapters__item href=/chapter/2>第二话</a></div>
                """);
        server.start();
        try {
            String host = server.base();
            var source = source("包子漫画5", "https://cn.webmota.com", "/search?q={{key}}",
                    "<js>java.getElements(\"id.chapter-items@class.comics-chapters@a"
                            + "&&id.chapters_other_list@class.comics-chapters@a\")</js>",
                    "a@text||span@text||text", "tag.a@href||href", "amp-img@img@src");
            var chapters = ReaderEngine.chapters(new ReaderEngine.Book(source, "测试漫画", "", "", "", host + "/topic", ""));
            assertEquals(List.of("第一话", "第二话"), chapters.stream().map(chapter -> chapter.title).toList());
            assertEquals(host + "/chapter/1?x=1&y=2", chapters.get(0).url);
            assertEquals(host + "/chapter/2", chapters.get(1).url);
        } finally {
            server.close();
        }
    }

    private ReaderSources.Source source(String name, String address, String search, String list, String title,
                                        String chapter, String content) throws Exception {
        JSONObject rule = new JSONObject().put("bookSourceType", ReaderSources.COMIC)
                .put("bookSourceName", name).put("bookSourceUrl", address).put("searchUrl", search)
                .put("ruleSearch", new JSONObject())
                .put("ruleToc", new JSONObject().put("chapterList", list).put("chapterName", title).put("chapterUrl", chapter))
                .put("ruleContent", new JSONObject().put("content", content));
        ReaderSources sources = new ReaderSources(new File(files.newFolder(), "catalog.json"), null);
        return sources.prepareText(rule.toString(), ReaderSources.COMIC).sources.get(0);
    }

    private static void serve(ReaderHttpFixture server, String path, String body) {
        server.on(path, request -> new ReaderHttpFixture.Response(body, "text/html"));
    }
}
