
# YTPlaylistSync
[![Download YTPlaylistSync](https://a.fsdn.com/con/app/sf-download-button)](https://sourceforge.net/projects/ytplaylistsync/files/latest/download)

We are all listening to music at some points. You are probably using Spotify, Youtube premium or other known app to listen your favorite songs.
But what if you could use an open-source application which doesn't require any account or personal information and can also save you from using your precious mobile data.


## Usage

This app is designed to allow you to download your playlists along with their metadata from Youtube and to keep them up-to-date.

It is made of two screens, and follows the light or dark theme of the device.

### Library

Add a playlist with its link, or share it to the app from YouTube. Each playlist takes the color of its cover and fills up while it syncs.

- Press the sync button of a playlist to download its new songs, or "Sync all" for the whole library. By default, songs already downloaded are not downloaded again.
- Two playlists are downloaded at a time, the others wait for their turn. Downloads go on when you leave the app, and can be stopped from the notification.
- Tap a playlist to open it online or to remove it. You can also swipe it away. The music already downloaded stays on the device.

The music is saved in `Music/<playlist name>`.

### Single file

Paste a link to download one video or song to the `Download` folder, as MP3, as MP4, or with your own yt-dlp options (see the technical section).

### Settings

Download on Wi-Fi only, skip the songs already downloaded, and add the cover art to the MP3 files.

## Technical

This app uses [yt-dlp](https://github.com/yt-dlp/yt-dlp) to download the content and ffmpeg to execute the conversions thanks to [youtubedl-android package](https://github.com/yausername/youtubedl-android).
With the "Custom" format of the single file screen, you can input anything that can be used with yt-dlp, except there is two options that are not overridable:

1. The output will always download the content in the download directory. This is because you don't want to write the full path of android folders. So don't use the command "-o"

2. Non-ascii characters will always be removed from the filename to prevent error. So the "--restrict-filenames" command will always be applied.

#### additional informations
When trying to download or update a playlist, the app will sometimes tell you that It didn't work correctly but in fact everything goes well. It's because yt-dlp is not always updated with the changes from its supported web sites and cannot handle every situation perfectly cause there is too many. By the way, this app was designed to work with Youtube. I don't know what will be the behavior with other supported site of yt-dlp, you may encounter some fortunate (or not) surprise.


## Issues
If you find any bugs or have any request about an enhancement for the software don't hesitate to add in the Issues tab and I will be glad to try to answer your request.


## License

[MIT](https://github.com/Marinos33/YTPlaylistSync/blob/main/LICENSE)


## Contributing

Contributions are always welcome!
You can open a pull request if you want to help me improve this app.
 
