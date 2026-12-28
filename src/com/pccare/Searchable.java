package com.pccare;

/** Экран, который фильтрует своё содержимое строкой из верхнего поиска в шапке окна. */
public interface Searchable {
    /** Применить строку поиска; пустая строка сбрасывает фильтр. */
    void setSearchQuery(String query);
}
