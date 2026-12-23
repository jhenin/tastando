package com.extra.han.musictouch

import kotlin.test.Test
import kotlin.test.assertEquals

class ReleaseTest {
    @Test fun reads() = assertEquals(Release(2, "0.2"), Release.parse("versionCode=2\nversionName=0.2\n"))

    @Test fun refusesAnythingElse() {
        for (text in listOf("", "<html>Sign in \\u00zz</html>", "versionCode=two\nversionName=0.2", "versionCode=2"))
            assertEquals(null, Release.parse(text), text)
    }
}
