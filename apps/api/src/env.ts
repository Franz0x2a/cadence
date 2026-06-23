export interface Env {
  DB: D1Database;
  APP_TIMEZONE: string;
  COOKIE_NAME: string;
  SESSION_SECRET: string;
  TELEGRAM_BOT_TOKEN?: string;
  TELEGRAM_CHAT_ID?: string;
}
