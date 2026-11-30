# solace-temp
This is a campsite reservation management app created using kotlin in android studio that allows users, owners and administrators to access, list and manage campsites. 

## Team Members:
* Samuel Gillies - sbgillie-png
* Kwasi Frimpong Owusu-Ansah - Kwasi-oa
* Khaled Khereis - Jellymans-code
* Alyssa Menezes - alyssamenezes
* Oluwaseun Adegbite - Oluwaseun-30
* William King - kving1 

## Wiki Page
This [wiki page](https://github.com/CMPUT301F26solace/solace-temp/wiki) contains extra information about our app which includes UI mockups, storyboard sequences, user story planning etc. 

## Overview
**Solace** is a role-based Android campsite reservation and lottery management application built with **Kotlin**, **Jetpack Compose (Material 3)**, and **Firebase (Cloud Firestore & Storage)**. Designed around passwordless, persistent device-based identification, the app connects **Entrants**, **Campsite Owners**, and **Administrators** in one unified workflow—from discovering campsites and scanning promotional QR codes to running fair reservation lotteries, messaging owners directly, and moderating platform activity.

## Features

### Entrants
- **Campsite Discovery & Filtering:** Browse available campsites and filter by location/name, date range, and guest capacity.
- **QR Code Scanning:** Scan campsite promotional QR codes (`solace://campsite/{id}`) using the built-in camera scanner to jump straight to a listing.
- **Lottery Waitlists & Bookings:** Join or leave campsite lottery waitlists, receive automated draw results and system notifications, accept or decline winning invitations, agree to campsite rules, and confirm bookings.
- **Reservations & CSV Export:** Track active, past, and cancelled reservations, cancel upcoming trips, and export cancellation records as RFC-4180 CSV files.
- **Ratings & Reviews:** Submit star ratings, written reviews, and review photos for campsites.
- **Profile & Privacy Controls:** Customize profile details and avatar photos, toggle notification preferences, or permanently delete your profile and waitlist entries.

### Campsite Owners
- **Campsite Management:** Create and edit campsite listings with descriptions, locations, pricing, max occupancy, amenities, tags, rules/policies, cover photos, and generated QR codes.
- **Single & Joint Lotteries:** Configure lottery registration/booking windows, winner limits, and waitlist capacities—including multi-owner joint lotteries via co-owner invitations.
- **Waitlist & Draw Controls:** Inspect waitlisted entrants, trigger lottery draws or redraws, and broadcast announcements to waitlisted entrants with a sent-notifications log.
- **Calendar & Reservation Tracking:** View booked and available dates on a monthly calendar and manage or cancel campsite reservations.

### Direct Messaging (Entrants & Owners)
- **2-Way Real-Time Chat:** Message campsite owners or entrants from listings, reservations, or the shared Messages inbox with unread counts and read receipts.
- **Rich Media & Reactions:** Send text messages, upload compressed camera/gallery photos (via Cloudinary), search and send GIFs (via Klipy), view images in a full-screen lightbox, and add emoji reactions.

### Administrators
- **Role Switching:** Switch seamlessly between Admin, Owner, and Entrant views within a single profile.
- **Campsite & User Moderation:** Inspect and remove flagged or policy-violating campsites (with dependency warnings for active reservations and open lotteries), user profiles, and campsite owners.
- **Audit & Content Logs:** Review 1-to-1 communication audit logs, system notification logs, uploaded media assets (campsite photos and avatars), and campsite ratings/reviews with full removal audit trails.

### Tech Stack
- **UI:** Jetpack Compose, Material 3, Compose Navigation, Coil (images & GIFs)
- **Backend & Storage:** Firebase Firestore, Firebase Storage, Cloudinary (chat media), OkHttp
- **Utilities:** ZXing (QR generation & scanning), Klipy API (GIF search), ExifInterface, Android `FileProvider` & `NotificationManager`

## License
[GPL-3.0 license](https://github.com/CMPUT301F26solace/solace-temp/blob/main/LICENSE)
