// ElevenLabs voice: low-latency streaming text-to-speech and Scribe speech-to-text.
import { config } from '../config.js';

const API = 'https://api.elevenlabs.io/v1';

/** Strips Markdown and links so the voice reads clean sentences. */
export function speakable(text) {
  return String(text || '')
    .replace(/```[\s\S]*?```/g, ' ')
    .replace(/`([^`]*)`/g, '$1')
    .replace(/!\[[^\]]*\]\([^)]*\)/g, ' ')
    .replace(/\[([^\]]+)\]\([^)]*\)/g, '$1')
    .replace(/\[\d+\]/g, '')
    .replace(/https?:\/\/\S+/g, '')
    .replace(/[*_#>|~]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 2500);
}

/** Returns the ElevenLabs streaming response (audio/mpeg body) for text. */
export async function elevenTTS(text, { voice, signal } = {}) {
  const v = /^[A-Za-z0-9]{10,40}$/.test(voice || '') ? voice : config.elevenVoice;
  const r = await fetch(`${API}/text-to-speech/${v}/stream?output_format=mp3_44100_64&optimize_streaming_latency=3`, {
    method: 'POST',
    headers: { 'xi-api-key': config.elevenKey, 'content-type': 'application/json', accept: 'audio/mpeg' },
    body: JSON.stringify({ text, model_id: config.elevenModel, voice_settings: { stability: 0.45, similarity_boost: 0.8, style: 0.15, use_speaker_boost: true } }),
    signal,
  });
  if (!r.ok) throw Object.assign(new Error(`elevenlabs tts ${r.status}: ${(await r.text().catch(() => '')).slice(0, 200)}`), { status: r.status });
  return r;
}

/** Speech-to-text with ElevenLabs Scribe. */
export async function elevenSTT(blob, filename, language) {
  const fd = new FormData();
  fd.append('model_id', 'scribe_v1');
  fd.append('file', blob, filename || 'turn.wav');
  if (language) fd.append('language_code', language === 'hi' ? 'hin' : 'eng');
  fd.append('tag_audio_events', 'false');
  const r = await fetch(`${API}/speech-to-text`, { method: 'POST', headers: { 'xi-api-key': config.elevenKey }, body: fd });
  if (!r.ok) throw Object.assign(new Error(`elevenlabs stt ${r.status}: ${(await r.text().catch(() => '')).slice(0, 200)}`), { status: r.status });
  const j = await r.json();
  return String(j.text || '').trim();
}
