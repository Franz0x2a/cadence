import type { Config } from "tailwindcss";
import animate from "tailwindcss-animate";

export default {
  darkMode: ["class"],
  content: ["./index.html", "./src/**/*.{ts,tsx}"],
  theme: {
    extend: {
      fontFamily: {
        sans: ["Aptos", "Segoe UI", "ui-sans-serif", "system-ui", "sans-serif"]
      }
    }
  },
  plugins: [animate]
} satisfies Config;
