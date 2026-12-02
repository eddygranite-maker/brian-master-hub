# Brian 2.11 — current TV remote + live voice

This combines the supplied current Android app module (TV remote and morning briefing) with the complete Android/Vercel project structure and adds an OpenAI Realtime conversation screen. The existing “Talk to Brian” speech command remains; a separate “Live conversation with Brian” button opens the new conversation.

## Included
- Current TV remote, Google Home and morning briefing source from your uploaded app folder.
- OpenAI Realtime voice connection and on/off commands through the existing Google Home controller.
- Secure short-lived voice tokens from `backend/api/realtime-token.mjs`.
- Existing build setup; version code 20 and version 2.11.

## Setup before using Live Voice
The Vercel backend must be deployed and configured with `OPENAI_API_KEY` and `BRIAN_APP_TOKEN`. Set `OPENAI_REALTIME_MODEL` only if you need a model other than the default in the endpoint. In Android Studio, set `BRIAN_API_URL` and `BRIAN_APP_TOKEN` in Gradle properties as described by the project's setup guide. Keep the OpenAI server key only in Vercel; never add it to Android source.
Google Home must be linked and microphone permission granted. This voice preview supports named Google Home light/plug on/off only. It does not yet control TV apps, brightness or colour.

## Validation
The Vercel endpoint has passing mocked Node tests from the included `backend/test/realtime-token.test.mjs`. Android compilation still needs to run in your Android Studio; this environment cannot fetch the Gradle distribution. Test on your phone, especially voice playback, interruptions, Bluetooth audio and one named lamp before relying on it.
