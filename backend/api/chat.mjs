const GEMINI_API_ROOT = "https://generativelanguage.googleapis.com/v1beta/models";

export default async function handler(request, response) {
  if (request.method !== "POST") {
    response.setHeader("Allow", "POST");
    return response.status(405).json({ error: "Use POST." });
  }

  const apiKey = process.env.GEMINI_API_KEY;
  const expectedToken = process.env.BRIAN_APP_TOKEN;
  if (!apiKey || !expectedToken) {
    return response.status(503).json({ error: "Brian's free Gemini service is not configured yet." });
  }

  if (request.headers["x-brian-token"] !== expectedToken) {
    return response.status(401).json({ error: "This copy of Brian is not authorised." });
  }

  const messages = Array.isArray(request.body?.messages)
    ? request.body.messages.slice(-12)
    : [];
  if (messages.length === 0) {
    return response.status(400).json({ error: "Please send a message." });
  }

  const model = process.env.GEMINI_CHAT_MODEL || "gemini-3.7-flash";
  const endpoint = `${GEMINI_API_ROOT}/${encodeURIComponent(model)}:generateContent`;
  const contents = messages.map((message) => ({
    role: message.role === "assistant" ? "model" : "user",
    parts: [{ text: String(message.content || "").slice(0, 8000) }]
  }));

  try {
    const geminiResponse = await fetch(endpoint, {
      method: "POST",
      headers: {
        "x-goog-api-key": apiKey,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        systemInstruction: {
          parts: [{
            text:
              "You are Brian, Ed's friendly personal AI assistant. Use British English. " +
              "Be practical, concise and warm. Never claim that you completed an action " +
              "unless the app confirms it."
          }]
        },
        contents,
        generationConfig: { maxOutputTokens: 700 }
      })
    });

    const result = await geminiResponse.json();
    if (!geminiResponse.ok) {
      console.error("Gemini request failed", geminiResponse.status, result?.error?.status);
      return response.status(502).json({ error: "Brian's free Gemini service could not answer." });
    }

    const reply = (result?.candidates?.[0]?.content?.parts || [])
      .map((part) => typeof part?.text === "string" ? part.text : "")
      .join("\n")
      .trim();
    if (!reply) {
      return response.status(502).json({ error: "Brian received an empty Gemini response." });
    }

    return response.status(200).json({ reply });
  } catch (error) {
    console.error("Brian Gemini chat error", error instanceof Error ? error.message : "Unknown error");
    return response.status(500).json({ error: "Brian's AI service is temporarily unavailable." });
  }
}
