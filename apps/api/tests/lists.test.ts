import { describe, expect, it } from "vitest";
import { canChangeCustomFieldType, normalizeCustomFieldOptions } from "../src/routes/custom-fields";
import { hasDuplicateIds, normalizeSortOrders } from "../src/routes/lists";

describe("normalizeSortOrders", () => {
  it("turns ordered ids into stable integer positions", () => {
    expect(normalizeSortOrders(["list_b", "list_a"])).toEqual([
      { id: "list_b", sortOrder: 1000 },
      { id: "list_a", sortOrder: 2000 }
    ]);
  });
});

describe("hasDuplicateIds", () => {
  it("detects duplicate ids", () => {
    expect(hasDuplicateIds(["a", "a"])).toBe(true);
    expect(hasDuplicateIds(["a", "b"])).toBe(false);
  });
});

describe("normalizeCustomFieldOptions", () => {
  it("rejects options on non-select custom fields", () => {
    expect(normalizeCustomFieldOptions({ type: "text", options: ["A"] })).toEqual({
      success: false,
      error: "Only single_select custom fields can define options"
    });
  });

  it("requires at least one option for single_select custom fields", () => {
    expect(normalizeCustomFieldOptions({ type: "single_select" })).toEqual({
      success: false,
      error: "single_select custom fields require at least one option"
    });
  });

  it("normalizes single_select options to JSON", () => {
    expect(normalizeCustomFieldOptions({ type: "single_select", options: ["A", "B"] })).toEqual({
      success: true,
      optionsJson: "[\"A\",\"B\"]"
    });
  });

  it("normalizes non-select options to null", () => {
    expect(normalizeCustomFieldOptions({ type: "text" })).toEqual({
      success: true,
      optionsJson: null
    });
  });
});

describe("canChangeCustomFieldType", () => {
  it("rejects type changes when values already reference the field", () => {
    expect(canChangeCustomFieldType({ currentType: "text", nextType: "number", hasValues: true })).toEqual({
      success: false,
      error: "Custom field type cannot be changed while values exist"
    });
  });

  it("allows same-type updates when values already reference the field", () => {
    expect(canChangeCustomFieldType({ currentType: "text", nextType: "text", hasValues: true })).toEqual({
      success: true
    });
  });
});
