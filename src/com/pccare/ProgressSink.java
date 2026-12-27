package com.pccare;

/** Приёмник хода длительной операции: что делаем сейчас и сколько объектов уже обработано. */
public interface ProgressSink {
    /**
     * @param done   сколько объектов обработано (>=0), либо -1 — просто сообщение без шкалы
     * @param total  всего объектов (>0), либо -1 — без шкалы
     * @param detail что делается сейчас
     */
    void step(int done, int total, String detail);

    /** Пояснение без изменения шкалы: ожидание, сообщение, результат. */
    default void info(String detail) { step(-1, -1, detail); }

    /** Постоянный detail без добавления строки в журнал. */
    default void detail(String detail) {}

    ProgressSink NONE = (done, total, detail) -> {};
}
