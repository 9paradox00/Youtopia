package io.github.youtopia.data;

import com.liskovsoft.youtubeapi.search.SearchTagStorage;

import java.util.ArrayList;
import java.util.List;

/**
 * What was searched for, as the core keeps it on the phone for each account. It writes down every search itself, but
 * tells of them only when YouTube has no suggestions, and clears the history on YouTube along with its own.
 *
 * <p>It's Java because what it takes from the core is internal there, which only Kotlin minds.
 */
final class PastSearches {
    private PastSearches() {
    }

    /** The last one first. */
    static List<String> all() {
        List<String> searches = new ArrayList<>();
        for (String kept : SearchTagStorage.getTags()) {
            if (kept != null && !kept.trim().isEmpty()) searches.add(kept);
        }
        return searches;
    }

    static void remove(String search) {
        SearchTagStorage.removeTag(search);
    }

    static void clear() {
        SearchTagStorage.clear();
    }
}
