# README: NeonTube – Video and Music Downloader for Android

## Project Overview
NeonTube is an Android app that downloads video, music or files from a link: YouTube, Instagram, X, Facebook and other sites supported by yt-dlp. It has a neon-themed interface with a live progress ring, plus About me and Contact me pages.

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
* **Email service:** FormSubmit

## How to Use

### Build the APK
1. Install Android Studio and Python 3.12.
2. Open the project folder and wait for Gradle sync to finish.
3. Select **Build → Build APK(s)** (or **Generate APKs**).
4. Find the file at NeonTube.apk.

### Download a video or song
1. Install and open the app.
2. Paste a link.
3. Choose **Video**, **Music** or **Other**.
4. Tap **Download**.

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
