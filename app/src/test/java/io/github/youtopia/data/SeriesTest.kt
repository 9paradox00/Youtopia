package io.github.youtopia.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SeriesTest {
    private fun video(title: String) = Video(title, title, subtitle = "Some Channel • 1 view")

    /** @param published what comes after it and before, the newest first */
    private fun assertNext(expected: String?, of: String, vararg published: String) =
        assertEquals(of, expected, published.map(::video).partAfter(video(of))?.title)

    @Test
    fun theNextNumberInTheSamePlace() {
        assertNext("Влог #16 | Лес", "Поход в горы | Влог #15", "Влог #17", "Влог #16 | Лес", "Влог #14")
        assertNext("СЛОЖНАЯ партия белыми [ШКД №75]", "ВОТ ЭТО ХОД! 🔥 Моя игра с чемпионом [ШКД №74]", "Другое #75", "СЛОЖНАЯ партия белыми [ШКД №75]")
        assertNext("СТРАННЫЕ НАХОДКИ 5", "СТРАННЫЕ НАХОДКИ 4 🍒", "СТРАННЫЕ НАХОДКИ 5", "Совсем другая 5")
        assertNext("Основы рисования / #2 – Тень", "Основы рисования / #1 – Линия", "Основы музыки / #2 – Ритм", "Основы рисования / #2 – Тень")
        assertNext("6 серия. Побег", "5 серия. Начало", "7 серия. Конец", "6 серия. Побег")
        assertNext("The Show S2E6 The Last", "The Show S2E5 Before It", "The Show S2E6 The Last")
        assertNext("物語 第4話", "物語 第3話", "物語 第5話", "物語 第4話")
        assertNext("Kurs, Teil 3: Ende", "Kurs, Teil 2: Mitte", "Kurs, Teil 3: Ende")
    }

    @Test
    fun ofSeveralTheMostAlikeOrTheClosest() {
        assertNext(
            "УЖЕ 80%🔥СТРОИМ БОЛЬШОЙ ЗАМОК🔥СТРИМ 5 из 10", "НАЧАЛО🔥СТРОИМ БОЛЬШОЙ ЗАМОК🔥СТРИМ 4 из 10",
            "СТРОИМ МАЛЕНЬКИЙ ДОМ🔥СТРИМ 5 из 12", "ДРУГОЕ🔥СТРИМ 5 из 10", "УЖЕ 80%🔥СТРОИМ БОЛЬШОЙ ЗАМОК🔥СТРИМ 5 из 10",
        )
        assertNext("Part 2, the first time", "Part 1", "Part 2 again", "Part 2, the first time", "Part 1", "Part 2 of what was before")
    }

    @Test
    fun theSecondOfWhatHasNoNumber() {
        assertNext("НАЙДИ ПРЕДМЕТ #2 | Гости", "НАЙДИ ПРЕДМЕТ | Друзья", "НАЙДИ ПРЕДМЕТ #3", "НАЙДИ ПРЕДМЕТ #2 | Гости")
        assertNext(null, "Влог | Друзья", "Влог #2")
    }

    @Test
    fun whatIsNotAPart() {
        assertNext(null, "Обзор телефона за 15%", "Обзор телефона за 16%")
        assertNext(null, "Итоги 2026", "Итоги 2027")
        assertNext(null, "Стрим 24/7", "Стрим 25/7")
        assertNext(null, "Новая модель 18 лучше старой 17? Разбор", "Новая модель 18 вышла, а старой 18 нет")
        assertNext(null, "Топ #5 игр", "Кот #6 спит")
        assertNext(null, "Просто видео", "И ещё одно")
        assertEquals(false, video("Итоги 2026 года").isNumbered)
        assertEquals(true, video("Влог #15").isNumbered)
    }
}
