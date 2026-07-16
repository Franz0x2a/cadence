// @vitest-environment node

import { describe, expect, it } from "vitest";
import config from "../vite.config";

describe("Vite development server", () => {
  it("proxies same-origin API requests to the Quarkus development server", () => {
    expect(config.server).toEqual({
      port: 5173,
      proxy: {
        "/api": {
          target: "http://127.0.0.1:8080",
          changeOrigin: true
        }
      }
    });
  });
});
