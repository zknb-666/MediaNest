package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class HomeLoadStateTest {
    @Test
    public void latestCategoryIsQueuedAndStaleCompletionIsRejected() {
        HomeLoadState state = new HomeLoadState();
        assertTrue(state.begin("home"));
        int homeToken = state.generation();

        assertFalse(state.begin("movie"));
        assertFalse(state.begin("tv"));
        assertFalse(state.isCurrent(homeToken, "home", "tv"));
        assertTrue(state.finish(homeToken));
        assertEquals("tv", state.takePending());

        assertTrue(state.begin("tv"));
        int tvToken = state.generation();
        assertTrue(state.isCurrent(tvToken, "tv", "tv"));
        assertFalse(state.isCurrent(homeToken, "home", "tv"));
        assertTrue(state.finish(tvToken));
        assertNull(state.takePending());
    }

    @Test
    public void returningToActiveCategoryCancelsSupersededRequest() {
        HomeLoadState state = new HomeLoadState();
        assertTrue(state.begin("home"));
        int token = state.generation();

        assertFalse(state.begin("movie"));
        assertFalse(state.begin("home"));
        assertTrue(state.isCurrent(token, "home", "home"));
        assertTrue(state.finish(token));
        assertNull(state.takePending());
    }

    @Test
    public void oldMetadataCannotApplyAfterNextGenerationStarts() {
        HomeLoadState state = new HomeLoadState();
        assertTrue(state.begin("home"));
        int oldToken = state.generation();
        assertFalse(state.begin("movie"));
        assertTrue(state.finish(oldToken));
        assertTrue(state.begin("movie"));
        int movieToken = state.generation();

        assertFalse(state.isCurrent(oldToken, "home", "movie"));
        assertFalse(state.finish(oldToken));
        assertTrue(state.isCurrent(movieToken, "movie", "movie"));
        assertNull(state.takePending());
    }

    @Test
    public void metadataFromCompletedCurrentLoadRemainsValid() {
        HomeLoadState state = new HomeLoadState();
        assertTrue(state.begin("movie"));
        int token = state.generation();
        assertTrue(state.finish(token));

        assertTrue(state.isCurrent(token, "movie", "movie"));
        assertFalse(state.isCurrent(token, "movie", "tv"));
    }

    @Test
    public void destructionInvalidatesCallbacksWithoutStartingPendingWork() {
        HomeLoadState state = new HomeLoadState();
        assertTrue(state.begin("home"));
        int token = state.generation();
        assertFalse(state.begin("movie"));

        state.invalidate();
        assertFalse(state.isCurrent(token, "home", "movie"));
        assertFalse(state.finish(token));
        assertNull(state.takePending());
    }
}
