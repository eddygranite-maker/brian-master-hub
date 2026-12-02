const GEMINI_TOKEN_URL = "https://generativelanguage.googleapis.com/v1beta/auth_tokens";

export default async function handler(request, response) {
  if (request.method !== "POST") {
    response.setHeader("Allow", "POST");
    return response.status(405).json({ error: "Use POST." });
  }

  const apiKey = process.env.GEMINI_API_KEY;
  const expectedToken = process.env.BRIAN_APP_TOKEN;
  if (!apiKey || !expectedToken) {
    return response.status(503).json({ error: "Brian's free Gemini voice service is not configured yet." });
  }

  if (request.headers["x-brian-token"] !== expectedToken) {
    return response.status(401).json({ error: "This copy of Brian is not authorised." });
  }

  try {
    const geminiResponse = await fetch(GEMINI_TOKEN_URL, {
      method: "POST",
      headers: {
        "x-goog-api-key": apiKey,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({ uses: 1 })
    });

    const result = await geminiResponse.json();
    if (!geminiResponse.ok) {
      console.error("Gemini token failed", geminiResponse.status, result?.error?.status);
      return response.status(502).json({ error: "Brian's free live voice service could not start." });
    }

    if (typeof result?.name !== "string" || !result.name) {
      return response.status(502).json({ error: "Gemini did not return a voice session token." });
    }

    return response.status(200).json({ value: result.name });
  } catch (error) {
    console.error("Brian Gemini token error", error instanceof Error ? error.message : "Unknown error");
    return response.status(500).json({ error: "Brian's voice service is temporarily unavailable." });
  }
}
