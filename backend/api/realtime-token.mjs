import { timingSafeEqual } from 'node:crypto';

export default async function handler(req, res) {
  res.setHeader('Cache-Control', 'no-store');
  if (req.method !== 'POST') {
    res.setHeader('Allow', 'POST');
    return res.status(405).json({ error: 'Use POST.' });
  }
  const expected = process.env.BRIAN_APP_TOKEN;
  const key = process.env.OPENAI_API_KEY;
  if (!expected || !key) return res.status(503).json({ error: 'OpenAI live voice has not been connected yet.' });
  const supplied = req.headers['x-brian-token'];
  if (typeof supplied !== 'string' || Buffer.byteLength(supplied) !== Buffer.byteLength(expected) ||
      !timingSafeEqual(Buffer.from(supplied), Buffer.from(expected))) {
    return res.status(401).json({ error: 'This copy of Brian is not authorised.' });
  }
  const model = process.env.OPENAI_REALTIME_MODEL || 'gpt-realtime-2.1';
  try {
    const upstream = await fetch('https://api.openai.com/v1/realtime/client_secrets', {
      method: 'POST',
      signal: AbortSignal.timeout(15000),
      headers: { Authorization: `Bearer ${key}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({
        expires_after: { anchor: 'created_at', seconds: 60 },
        session: {
          type: 'realtime', model, output_modalities: ['audio'], max_output_tokens: 600,
          instructions: "You are Brian, Ed's British personal assistant. Speak calmly and briefly. " +
            "Use control_home_device only for explicitly requested on/off changes to named lights or plugs. " +
            "Ask for clarification if the device or action is ambiguous. Never operate locks, alarms, cooking or safety equipment. " +
            "The tool cannot change colour, brightness, launch TV apps or set reminders. Explain unsupported requests honestly. " +
            "Wait for every tool result. An accepted command is not verification of the physical device state. " +
            "Never claim success on failed or unknown results; do not automatically retry timed-out commands.",
          audio: {
            input: { format: { type: 'audio/pcm', rate: 24000 },
              noise_reduction: { type: 'near_field' },
              transcription: { model: 'gpt-4o-mini-transcribe', language: 'en' },
              turn_detection: { type: 'server_vad', create_response: true, interrupt_response: true, silence_duration_ms: 650 } },
            output: { format: { type: 'audio/pcm', rate: 24000 }, voice: 'cedar' }
          },
          tools: [{ type: 'function', name: 'control_home_device',
            description: 'Send an on/off command to one named Google Home light or plug.',
            parameters: { type: 'object', properties: {
              device: { type: 'string', description: 'The device name supplied by Ed.' },
              turn_on: { type: 'boolean' }
            }, required: ['device', 'turn_on'], additionalProperties: false } }],
          tool_choice: 'auto'
        }
      })
    });
    if (!upstream.ok) return res.status(502).json({ error: 'OpenAI could not start voice. Check the server account, billing and model access.' });
    const body = await upstream.json();
    if (typeof body.value !== 'string' || !body.value) return res.status(502).json({ error: 'The voice service returned no session token.' });
    return res.status(200).json({ value: body.value, expires_at: body.expires_at, model });
  } catch {
    return res.status(502).json({ error: 'The voice service is unavailable. Please try again.' });
  }
}
