declare module "mammoth/mammoth.browser" {
  export interface ExtractRawTextResult {
    value: string;
    messages: Array<{ type: string; message: string; [key: string]: unknown }>;
  }
  export function extractRawText(input: { arrayBuffer: ArrayBuffer }): Promise<ExtractRawTextResult>;
  const mammoth: { extractRawText: typeof extractRawText };
  export default mammoth;
}
