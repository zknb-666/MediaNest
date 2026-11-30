package com.juying.medianest.ui;

import com.juying.medianest.core.model.AudioTrack;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.SubtitleTrack;

import java.util.List;

/** Pure selection rules shared by the detail controls and their dialogs. */
final class DetailState {
    private DetailState() {
    }

    static int episodeNumber(MediaItem episode, int index) {
        return episode != null && episode.episodeCount > 0
                ? episode.episodeCount : index + 1;
    }

    static int episodeColumns(int viewMode, int episodeCount, int numericColumns) {
        return viewMode == 0 ? numericColumns : episodeCount;
    }

    static int currentEpisodeNumber(List<MediaItem> episodes, MediaItem current) {
        if (current == null || episodes == null) {
            return 0;
        }
        for (int i = 0; i < episodes.size(); i++) {
            MediaItem episode = episodes.get(i);
            if (episode == current || (current.guid != null && current.guid.length() > 0
                    && current.guid.equals(episode.guid))) {
                return episodeNumber(current, i);
            }
        }
        return current.episodeCount > 0 ? current.episodeCount : 0;
    }

    static MediaItem episodeForNumber(List<MediaItem> episodes, int number) {
        if (episodes == null) {
            return null;
        }
        for (int i = 0; i < episodes.size(); i++) {
            MediaItem episode = episodes.get(i);
            if (episodeNumber(episode, i) == number) {
                return episode;
            }
        }
        return null;
    }

    static int subtitleDialogIndex(List<SubtitleTrack> tracks, String guid) {
        return subtitleTrackIndex(tracks, guid) + 1;
    }

    static int subtitleDialogIndex(List<SubtitleTrack> tracks, String guid,
                                   boolean selectionExplicit) {
        if (selectionExplicit && (guid == null || guid.length() == 0)) {
            return 0;
        }
        return subtitleDialogIndex(tracks, guid);
    }

    private static int subtitleTrackIndex(List<SubtitleTrack> tracks, String guid) {
        if (tracks == null || tracks.isEmpty()) {
            return -1;
        }
        if (guid != null && guid.length() > 0) {
            for (int i = 0; i < tracks.size(); i++) {
                if (guid.equals(tracks.get(i).guid)) {
                    return i;
                }
            }
            return -1;
        }
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).isDefault) {
                return i;
            }
        }
        return -1;
    }

    static int audioTrackIndex(List<AudioTrack> tracks, String guid) {
        if (tracks == null || tracks.isEmpty()) {
            return -1;
        }
        if (guid != null && guid.length() > 0) {
            for (int i = 0; i < tracks.size(); i++) {
                if (guid.equals(tracks.get(i).guid)) {
                    return i;
                }
            }
        }
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).isDefault) {
                return i;
            }
        }
        return 0;
    }
}
