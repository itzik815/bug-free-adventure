package app.myvibe.data

import android.content.Intent
import android.net.Uri
import app.myvibe.domain.Song

/** A plain web link: it opens in the music app when installed, and in the browser when not. */
fun MusicApp.open(song: Song): Intent = Intent(
    Intent.ACTION_VIEW,
    when (this) {
        MusicApp.SPOTIFY -> Uri.parse("https://open.spotify.com/track/${song.spotifyId}")
        MusicApp.YOUTUBE_MUSIC -> Uri.parse("https://music.youtube.com/search?q=${Uri.encode(song.query)}")
        MusicApp.YOUTUBE -> Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(song.query)}")
    },
).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
