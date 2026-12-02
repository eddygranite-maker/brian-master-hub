# AI Brian 2.10 — Cast Button

Version 2.10 adds a Cast button, an Automations tab and a two-column landscape
dashboard. It keeps the free Gemini connection and existing Google Home controls.

## 1. Create the free key

1. Open https://aistudio.google.com/app/apikey
2. Sign in with your Google account.
3. Select **Create API key**.
4. Copy the new key. No payment card is required for the free tier.

## 2. Add it to Vercel

1. Open the existing `brian-ai-backend` project in Vercel.
2. Open **Settings**, then **Environment Variables**.
3. Add this variable:

```text
GEMINI_API_KEY=PASTE_YOUR_GOOGLE_AI_STUDIO_KEY
```

4. Keep the existing `BRIAN_APP_TOKEN` variable.
5. Save the new variable.

Do not put the Gemini key in the Android project.

## 3. Deploy the updated backend

Open PowerShell in this version's `backend` folder and run:

```powershell
npx vercel --prod
```

If Vercel asks which project to use, select the existing
`brian-ai-backend` project.

## 4. Prepare Android Studio

Add the same existing values to the bottom of the project `gradle.properties`:

```properties
BRIAN_API_URL=https://brian-ai-backend.vercel.app/api/chat
BRIAN_APP_TOKEN=YOUR_EXISTING_PRIVATE_TOKEN
```

Sync the project and press **Run**.

## 5. Test

1. Open **Personal** on Brian's dashboard.
2. Find **Cast music or TV**.
3. Tap the Cast icon.
4. Check that your compatible TVs and Nest speakers appear.
5. Rotate the phone to landscape and check that dashboard cards use two columns.
6. Open **Automations**. Automations created through Brian will appear with a
   **Run** button. Existing Google Home routines remain available through the
   **Open Google Home routines** button because Google does not expose them to
   other apps.

This first Cast version selects and connects to a device. Sending a chosen
song or programme from Brian will be added as the next stage. Streaming apps
can still be opened from the Music and TV buttons and use their own Cast controls.

The Gemini free tier has usage limits. Free-tier prompts may be used by Google
to improve its products.
