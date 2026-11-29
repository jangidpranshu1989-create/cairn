import nodemailer from 'nodemailer';
import { config } from './config.js';

const transport = config.smtpUrl ? nodemailer.createTransport(config.smtpUrl) : null;
if (!transport && config.isProd) console.warn('[mail] SMTP_URL is not set: password reset and verification emails are NOT sent. Set SMTP_URL to enable them.');

const mask = (e) => String(e).replace(/^(.).*?(@.*)$/, '$1***$2');

export async function sendMail(to, subject, text) {
  if (!transport) {
    // Production: never print the email. It carries one-time reset/verify links, and host logs are not a safe place for them.
    if (config.isProd) { console.warn(`[mail] not sent (no SMTP_URL): "${subject}" to ${mask(to)}`); return; }
    // Development fallback: print the email so links can be used locally.
    console.log(`\n[mail] to=${to}\n[mail] subject=${subject}\n${text}\n`);
    return;
  }
  await transport.sendMail({ from: config.mailFrom, to, subject, text });
}
