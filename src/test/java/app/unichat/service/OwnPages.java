package app.unichat.service;

import app.unichat.service.pages.Book;

/** Lets a test in another package give a session's views pages of its own ({@link WindowViews#useBook}). */
public final class OwnPages {
    private OwnPages() { }

    /** {@code views} draw {@code book}'s pages from now. */
    public static void use(WindowViews views, Book book) { views.useBook(book); }
}
