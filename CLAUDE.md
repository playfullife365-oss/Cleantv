# Notes for Claude

## YouTube voiceovers

For any voiceover or narration on upcoming YouTube videos (including scripts from the `/yt-*` skills),
use the ElevenLabs voice **Jays Voice**, a cloned voice in the user's own ElevenLabs account:

- Voice ID: `7eL7LSJsRAOTv6D19NGJ`
- Model: `eleven_multilingual_v2`
- Generate it through the Composio ElevenLabs connection (`ELEVENLABS_TEXT_TO_SPEECH`), at most 5,000
  characters per call; split longer scripts into ordered chunks with the same settings.
- Don't swap in a stock voice. If Jays Voice can't be used, say so and ask.
