package com.juying.medianest.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import com.juying.medianest.core.model.AudioTrack;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.SubtitleTrack;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class DetailStateTest {
    @Test
    public void episodeNumberUsesServerNumberWhenPresent() {
        MediaItem episode = episode(0, "ep-1");
        episode.episodeCount = 7;

        assertEquals(7, DetailState.episodeNumber(episode, 0));
    }

    @Test
    public void episodeNumberFallsBackToOneBasedPosition() {
        assertEquals(1, DetailState.episodeNumber(episode(0, "ep-1"), 0));
        assertEquals(2, DetailState.episodeNumber(episode(0, "ep-2"), 1));
    }

    @Test
    public void currentEpisodeNumberNormalizesFallbackSelection() {
        List<MediaItem> episodes = Arrays.asList(
                episode(0, "ep-1"), episode(0, "ep-2"), episode(5, "ep-3"));

        assertEquals(2, DetailState.currentEpisodeNumber(episodes, episodes.get(1)));
        assertEquals(5, DetailState.currentEpisodeNumber(episodes, episodes.get(2)));
    }

    @Test
    public void episodeForNumberMatchesFallbackPositionWhenServerNumbersAreZero() {
        List<MediaItem> episodes = Arrays.asList(
                episode(0, "ep-1"), episode(0, "ep-2"), episode(0, "ep-3"));

        assertSame(episodes.get(1), DetailState.episodeForNumber(episodes, 2));
        assertSame(episodes.get(2), DetailState.episodeForNumber(episodes, 3));
        assertNull(DetailState.episodeForNumber(episodes, 4));
    }

    @Test
    public void seasonLoadSelectionKeepsFallbackNumberForAllZeroEpisodes() {
        List<MediaItem> episodes = Arrays.asList(
                episode(0, "ep-1"), episode(0, "ep-2"), episode(0, "ep-3"));

        MediaItem selected = DetailState.episodeForNumber(episodes, 2);

        assertSame(episodes.get(1), selected);
        assertEquals(2, DetailState.currentEpisodeNumber(episodes, selected));
    }

    @Test
    public void currentEpisodeNumberIsZeroWithoutCurrentEpisode() {
        assertEquals(0, DetailState.currentEpisodeNumber(
                Collections.singletonList(episode(0, "ep-1")), null));
    }

    @Test
    public void episodeColumnsMatchRenderedLayoutModes() {
        assertEquals(15, DetailState.episodeColumns(0, 50, 15));
        assertEquals(50, DetailState.episodeColumns(1, 50, 15));
        assertEquals(1, DetailState.episodeColumns(1, 1, 15));
    }

    @Test
    public void thumbnailHorizontalMovementContinuesAcrossTheSingleRow() {
        int count = 50;
        int columns = DetailState.episodeColumns(1, count, 15);

        assertEquals(count, columns);
        for (int index = 0; index < count - 1; index++) {
            assertEquals(index + 1,
                    GridNavigation.moveWithoutRowWrap(index, count, columns, GridNavigation.RIGHT));
            assertEquals(index,
                    GridNavigation.moveWithoutRowWrap(index + 1, count, columns, GridNavigation.LEFT));
        }
        assertEquals(-1,
                GridNavigation.moveWithoutRowWrap(count - 1, count, columns, GridNavigation.RIGHT));
        assertEquals(-1,
                GridNavigation.moveWithoutRowWrap(0, count, columns, GridNavigation.LEFT));
    }

    @Test
    public void episodeNavigationPreservesNumericRowsAndThumbnailVerticalBounds() {
        int numericColumns = DetailState.episodeColumns(0, 50, 15);
        assertEquals(-1, GridNavigation.moveWithoutRowWrap(
                14, 50, numericColumns, GridNavigation.RIGHT));
        assertEquals(15, GridNavigation.moveWithoutRowWrap(
                0, 50, numericColumns, GridNavigation.DOWN));
        assertEquals(0, GridNavigation.moveWithoutRowWrap(
                15, 50, numericColumns, GridNavigation.UP));

        int thumbnailColumns = DetailState.episodeColumns(1, 50, 15);
        assertEquals(-1, GridNavigation.moveWithoutRowWrap(
                0, 50, thumbnailColumns, GridNavigation.DOWN));
        assertEquals(-1, GridNavigation.moveWithoutRowWrap(
                0, 50, thumbnailColumns, GridNavigation.UP));
    }

    @Test
    public void subtitleDialogSelectsDefaultTrackWhenGuidIsEmpty() {
        List<SubtitleTrack> tracks = Arrays.asList(subtitle(false), subtitle(true));

        assertEquals(2, DetailState.subtitleDialogIndex(tracks, ""));
    }

    @Test
    public void subtitleDialogSelectsOffWhenGuidIsEmptyAndNoTrackIsDefault() {
        assertEquals(0, DetailState.subtitleDialogIndex(
                Collections.singletonList(subtitle(false)), ""));
    }

    @Test
    public void subtitleDialogPrefersExplicitGuidOverDefault() {
        List<SubtitleTrack> tracks = Arrays.asList(subtitle(false), subtitle(true));
        tracks.get(0).guid = "first";
        tracks.get(0).isDefault = true;
        tracks.get(1).guid = "second";
        tracks.get(1).isDefault = false;

        assertEquals(2, DetailState.subtitleDialogIndex(tracks, "second"));
    }

    @Test
    public void subtitleDialogTreatsUnmatchedGuidAsOffLikeCollapsedControl() {
        assertEquals(0, DetailState.subtitleDialogIndex(
                Collections.singletonList(subtitle(true)), "missing"));
    }

    @Test
    public void audioDialogSelectsDefaultTrackWhenGuidIsEmpty() {
        List<AudioTrack> tracks = Arrays.asList(audio("first", false), audio("second", true));

        assertEquals(1, DetailState.audioTrackIndex(tracks, ""));
    }

    @Test
    public void audioDialogFallsBackToFirstTrackWhenGuidIsEmptyAndNoDefaultExists() {
        assertEquals(0, DetailState.audioTrackIndex(
                Collections.singletonList(audio("first", false)), ""));
    }

    @Test
    public void audioDialogPrefersExplicitGuidOverDefault() {
        List<AudioTrack> tracks = Arrays.asList(audio("first", true), audio("second", false));

        assertEquals(1, DetailState.audioTrackIndex(tracks, "second"));
    }

    @Test
    public void audioDialogFallsBackLikeCollapsedControlWhenGuidDoesNotMatch() {
        assertEquals(1, DetailState.audioTrackIndex(
                Arrays.asList(audio("first", false), audio("second", true)), "missing"));
    }

    @Test
    public void trackSelectionHandlesEmptyLists() {
        assertEquals(0, DetailState.subtitleDialogIndex(Collections.<SubtitleTrack>emptyList(), ""));
        assertEquals(-1, DetailState.audioTrackIndex(Collections.<AudioTrack>emptyList(), ""));
    }

    private static MediaItem episode(int number, String guid) {
        MediaItem episode = new MediaItem();
        episode.episodeCount = number;
        episode.guid = guid;
        return episode;
    }

    private static SubtitleTrack subtitle(boolean isDefault) {
        SubtitleTrack track = new SubtitleTrack();
        track.guid = isDefault ? "second" : "first";
        track.isDefault = isDefault;
        return track;
    }

    private static AudioTrack audio(String guid, boolean isDefault) {
        AudioTrack track = new AudioTrack();
        track.guid = guid;
        track.isDefault = isDefault;
        return track;
    }
}
