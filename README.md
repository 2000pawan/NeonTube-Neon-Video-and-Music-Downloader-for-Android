# README: NeonTube – Video and Music Downloader for Android

**[⬇️ Download NeonTube.apk (v2.0.0)](https://github.com/2000pawan/NeonTube-Neon-Video-and-Music-Downloader-for-Android/releases/download/v2.0.0/NeonTube.apk)** · Android 10 or newer

## Project Overview
NeonTube is an Android app that downloads video, music or files from a link: YouTube, Instagram, X, Facebook and other sites supported by yt-dlp. It has a neon-themed interface with a live progress ring, plus About me and Contact me pages.

## Screenshots

| Video | Music | Other |
| :---: | :---: | :---: |
| <img src="docs/screenshots/video.png" alt="Video" width="240"> | <img src="docs/screenshots/music.png" alt="Music" width="240"> | <img src="docs/screenshots/other.png" alt="Other" width="240"> |

| Downloading | Success |
| :---: | :---: |
| <img src="docs/screenshots/downloading.png" alt="Downloading" width="240"> | <img src="docs/screenshots/success.png" alt="Success" width="240"> |

*Screenshots show the app's interface rendered in a browser with sample data.*

## What It Does

| Tab | What you get | Example links |
| --- | --- | --- |
| **Video** | The video as MP4 where the site offers it, in your chosen quality | YouTube, Instagram, X, Facebook |
| **Music** | Only the sound, usually M4A | A song or any video with sound |
| **Other** | The file as it is | Image, PDF, ZIP, APK, MP3 |

## How It Works

1. You paste or share a link. The app picks the link out of any extra text.
2. yt-dlp reads the link and chooses the best format for your phone. For **Other**, a direct file is downloaded as it is.
3. If no video is found, the app searches the page's code for a video link.
4. If that also fails, the page opens inside the app. Play the video, then tap **Download this video**. This step is not used for Instagram.
5. Large files download in up to 8 parallel parts when the server allows it.
6. Android joins separate video and audio, or keeps only the sound for **Music**, when the format allows it.
7. The file is saved to `Downloads/NeonTube`, and the screen resets after 5 seconds.

## Problem Statement
Saving your own or permitted content for offline use often means using separate tools for video and music, many with cluttered screens. NeonTube brings both into one simple app.

## Inputs and Features
The app uses the following inputs:

* **Link:** the video or music URL (it can also be shared from other apps; extra text around the link is ignored)
* **Type:** Video (MP4), Music (usually M4A) or Other (any direct file link)
* **Quality:** up to 360p, 480p, 720p or 1080p for video

Other features:

* Progress ring and cancel button
* Large files download in up to 8 parallel parts when the server allows it
* For unknown sites, the app searches the page for the video; if needed it opens the page so you can play it and tap **Download this video**
* The screen resets 5 seconds after success or failure
* Files saved to `Downloads/NeonTube`
* Animated About me page with experience, research paper and projects
* Contact form that sends messages by email
* Social and coding profile links

## Solution Approach

* The interface is built with HTML, CSS and JavaScript, shown in an Android WebView.
* A Java bridge connects the interface to Python, which runs inside the app through Chaquopy.
* yt-dlp handles downloading, with yt-dlp-ejs and QuickJS running the JavaScript that YouTube requires.
* Android's MediaMuxer joins the separate video and audio streams.
* MediaStore saves the finished file to the Downloads folder.

## Limitations

* Video quality depends on the compatible formats each site offers.
* Private posts and posts that need a login cannot be downloaded.
* WhatsApp videos have no public link, so they cannot be downloaded.
* Copy-protected (DRM) services such as Netflix are not supported.
* One item per link: from a playlist or a multi-video post, only the first is saved.
* Sites change often, so yt-dlp may need updating and the app rebuilding.

## Benefits and Future Use

* One app for both video and music.
* No separate Python or FFmpeg installation on the phone.
* Possible additions: download history, playlist support and a download queue.

## Technical Details

* **Languages:** Java, Python, JavaScript, HTML, CSS
* **Libraries:** yt-dlp 2026.12.12, yt-dlp-ejs 0.9.0, QuickJS-ng 0.18.0
* **Build tools:** Android Studio, Gradle 8.9, Android Gradle Plugin 8.7.3, Chaquopy 16.1.0, Python 3.12
* **Requirements:** Android 10 or newer (arm64-v8a or x86_64)
* **Email service:** Web3Forms

## How to Download and Use

### Install the app
1. On your Android phone, download [NeonTube.apk](https://github.com/2000pawan/NeonTube-Neon-Video-and-Music-Downloader-for-Android/releases/download/v2.0.0/NeonTube.apk).
2. Open the file. If Android asks, allow your browser to install unknown apps.
3. Tap **Install**, then open NeonTube.

### Download a video, song or file
1. Copy a link, or use **Share** in another app and choose NeonTube.
2. Choose **Video**, **Music** or **Other**.
3. For video, choose the quality.
4. Tap **Download**.
5. Find the file in `Downloads/NeonTube`.

### Build from source
1. Install Android Studio and Python 3.12.
2. Open the project folder and wait for Gradle sync to finish.
3. Select **Build → Build APK(s)** (or **Generate APKs**).
4. Find the APK inside `app/build/outputs/apk/`.

## Responsible Use
Download only content that you own or have permission to save. Follow copyright law and the terms of the platform.

## Contact

* **Name:** Pawan Yadav
* **Email:** yaduvanshi2000pawan@gmail.com
* **GitHub:** https://github.com/2000pawan
* **LinkedIn:** https://linkedin.com/in/2000pawanyadav
* **Portfolio:** https://linktr.ee/2000yadav22

© All rights reserved by Pawan Yadav

Thank you for reviewing my project!
