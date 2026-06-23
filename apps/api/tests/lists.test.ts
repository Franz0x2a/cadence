import { describe, expect, it } from "vitest";
import { normalizeSortOrders } from "../src/routes/lists";

describe("normalizeSortOrders", () => {
  it("turns ordered ids into stable integer positions", () => {
    expect(normalizeSortOrders(["list_b", "list_a"])).toEqual([
      { id: "list_b", sortOrder: 1000 },
      { id: "list_a", sortOrder: 2000 }
    ]);
  });
});
