/**
 * Safe declarative workflow runner. Only explicitly registered handlers execute.
 * No eval, shell, arbitrary JavaScript, filesystem, or network access is exposed.
 */
export type WorkflowStepStatus = "queued" | "running" | "completed" | "failed" | "skipped";
export interface WorkflowStep { id: string; type: string; title: string; input?: Record<string, unknown>; requiresApproval?: boolean; }
export interface WorkflowDefinition { id: string; name: string; steps: WorkflowStep[]; }
export interface WorkflowStepResult { stepId: string; status: WorkflowStepStatus; output?: unknown; error?: string; durationMs: number; }
export type WorkflowHandler = (input: Record<string, unknown>, previous: Readonly<Record<string, unknown>>) => Promise<unknown>;
export interface WorkflowRunOptions { signal?: AbortSignal; approvedStepIds?: string[]; onStep?: (result: WorkflowStepResult) => void; }
export interface WorkflowRunResult { workflowId: string; status: "completed" | "partial" | "failed" | "cancelled"; outputs: Record<string, unknown>; steps: WorkflowStepResult[]; }
export async function runWorkflow(definition: WorkflowDefinition, handlers: ReadonlyMap<string, WorkflowHandler>, options: WorkflowRunOptions = {}): Promise<WorkflowRunResult> {
  const outputs: Record<string, unknown> = {}, results: WorkflowStepResult[] = [], seen = new Set<string>();
  const steps = definition.steps.slice(0, 50);
  const report = (result: WorkflowStepResult) => { results.push(result); options.onStep?.(result); };
  for (const step of steps) {
    if (options.signal?.aborted) { report({ stepId: step.id, status: "skipped", error: "Workflow cancelled.", durationMs: 0 }); continue; }
    if (!step.id || seen.has(step.id)) { report({ stepId: step.id || "unknown", status: "failed", error: "Step IDs must be non-empty and unique.", durationMs: 0 }); continue; }
    seen.add(step.id);
    if (step.requiresApproval && !options.approvedStepIds?.includes(step.id)) { report({ stepId: step.id, status: "skipped", error: "Explicit user approval is required.", durationMs: 0 }); continue; }
    const handler = handlers.get(step.type);
    if (!handler) { report({ stepId: step.id, status: "failed", error: "No handler registered for step type: " + step.type, durationMs: 0 }); continue; }
    const start = Date.now();
    try {
      const output = await handler(step.input ?? {}, Object.freeze({ ...outputs }));
      outputs[step.id] = output;
      report({ stepId: step.id, status: "completed", output, durationMs: Date.now() - start });
    } catch (error) {
      report({ stepId: step.id, status: "failed", error: error instanceof Error ? error.message : "Unknown workflow error", durationMs: Date.now() - start });
    }
  }
  const completed = results.filter(x => x.status === "completed").length, failed = results.some(x => x.status === "failed");
  const cancelled = options.signal?.aborted === true;
  return { workflowId: definition.id, status: cancelled ? "cancelled" : failed ? completed ? "partial" : "failed" : "completed", outputs, steps: results };
}
