import { describe, expect, it, vi, beforeEach } from 'vitest';
import { api } from '../api';
import { soundEngine } from '../sound';

describe('A1ex frontend API & SSE client', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('parses multi-event SSE streams including thinking, tool calls, and done', async () => {
    const chunks = [
      'event: run_started\ndata: {"runId":"r1","conversationId":"c1"}\n\n',
      'event: thinking\ndata: {"runId":"r1","delta":"先检查"}\n\n',
      'event: token\ndata: {"runId":"r1","delta":"你好，"}\n\nevent: token\ndata: {"runId":"r1","delta":"世界"}\n\n',
      'event: done\ndata: {"runId":"r1","messageId":"m1","totalTokens":42}\n\n',
    ];
    const encoder = new TextEncoder();
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        for (const chunk of chunks) controller.enqueue(encoder.encode(chunk));
        controller.close();
      },
    });

    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        new Response(stream, {
          status: 200,
          headers: { 'Content-Type': 'text/event-stream' },
        }),
      ),
    );

    const received: Array<{ event: string; data: Record<string, unknown> }> = [];
    await api.streamMessage('c1', { content: 'hi', enableTools: true }, (ev) => received.push(ev));

    expect(received.map((e) => e.event)).toEqual(['run_started', 'thinking', 'token', 'token', 'done']);
    expect(received[1].data.delta).toBe('先检查');
    expect(`${received[2].data.delta}${received[3].data.delta}`).toBe('你好，世界');
    expect(received[4].data.totalTokens).toBe(42);
  });

  it('surfaces backend ApiError message on HTTP error', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        new Response(JSON.stringify({ code: 'VALIDATION_ERROR', message: '工作区目录不存在' }), {
          status: 400,
          headers: { 'Content-Type': 'application/json' },
        }),
      ),
    );

    await expect(api.createWorkspace({ name: 'bad', rootPath: 'Z:\\missing' })).rejects.toThrow('工作区目录不存在');
  });

  it('toggles tactile sound engine cleanly without throwing in headless environment', () => {
    soundEngine.setEnabled(false);
    expect(soundEngine.isEnabled()).toBe(false);
    expect(() => soundEngine.playBriefingChime()).not.toThrow();
    soundEngine.setEnabled(true);
    expect(soundEngine.isEnabled()).toBe(true);
  });
});
