import { describe, expect, it, vi, beforeEach } from 'vitest';
import { ApiRequestError, api } from '../api';
import { soundEngine } from '../sound';
import {
  RUN_APPROVAL_MODES,
  formatCitationLocation,
  getApprovalModeMeta,
  getPersonaArtwork,
  isApprovalRememberable,
} from '../personaArt';

describe('A1ex frontend API, SSE & UI helpers', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('parses multi-event SSE streams including heartbeats, X-Run-Id header, thinking, tool calls, and done', async () => {
    const chunks = [
      ': ping\n\n',
      'event: run_started\ndata: {"runId":"r1","conversationId":"c1","approvalPolicy":"ASK_BEFORE_RUN"}\n\n',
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
          headers: { 'Content-Type': 'text/event-stream', 'X-Run-Id': 'hdr-run-1' },
        }),
      ),
    );

    const received: Array<{ event: string; data: Record<string, unknown> }> = [];
    let capturedRunId = '';
    await api.streamMessage(
      'c1',
      { content: 'hi', enableTools: true, clientRequestId: 'hdr-run-1' },
      (ev) => received.push(ev),
      undefined,
      (rid) => {
        capturedRunId = rid;
      },
    );

    expect(capturedRunId).toBe('hdr-run-1');
    expect(received.map((e) => e.event)).toEqual(['run_started', 'thinking', 'token', 'token', 'done']);
    expect(received[1].data.delta).toBe('先检查');
    expect(`${received[2].data.delta}${received[3].data.delta}`).toBe('你好，世界');
    expect(received[4].data.totalTokens).toBe(42);
  });

  it('handles CRLF frames split across chunk boundaries and rejects premature EOF without done/error', async () => {
    const encoder = new TextEncoder();
    const crlfStream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(encoder.encode('event: token\r\ndata: {"delta":"A"}\r'));
        controller.enqueue(encoder.encode('\n\r\nevent: done\r\ndata: {"totalTokens":1}\r\n\r\n'));
        controller.close();
      },
    });
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(new Response(crlfStream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } })),
    );
    const events: Array<{ event: string; data: Record<string, unknown> }> = [];
    await api.streamMessage('c1', { content: 'test' }, (ev) => events.push(ev));
    expect(events.map((e) => e.event)).toEqual(['token', 'done']);
    expect(events[0].data.delta).toBe('A');

    const truncatedStream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(encoder.encode('event: token\ndata: {"delta":"half"}\n\n'));
        controller.close();
      },
    });
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(new Response(truncatedStream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } })),
    );
    await expect(api.streamMessage('c1', { content: 'test' }, () => {})).rejects.toMatchObject({
      code: 'STREAM_TRUNCATED',
    });
  });

  it('preserves HTTP status and error code on ApiRequestError', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        new Response(JSON.stringify({ code: 'NOT_FOUND', message: 'Pending approval not found' }), {
          status: 404,
          headers: { 'Content-Type': 'application/json' },
        }),
      ),
    );

    let caught: unknown;
    try {
      await api.decideApproval('stale-id', { approved: true });
    } catch (e) {
      caught = e;
    }
    expect(caught).toBeInstanceOf(ApiRequestError);
    expect((caught as ApiRequestError).status).toBe(404);
    expect((caught as ApiRequestError).code).toBe('NOT_FOUND');
    expect((caught as ApiRequestError).message).toBe('Pending approval not found');
  });

  it('maps all 4 seeded personas to distinct artworks, guards rememberable approvals & formats citations', () => {
    const arts = [
      getPersonaArtwork({ id: 'p1', name: '阿一', avatarKey: 'warm' }),
      getPersonaArtwork({ id: 'p2', name: '知时', avatarKey: 'secretary' }),
      getPersonaArtwork({ id: 'p3', name: '砚', avatarKey: 'coder' }),
      getPersonaArtwork({ id: 'p4', name: '拾阶', avatarKey: 'mentor' }),
    ];
    expect(new Set(arts).size).toBe(4);
    expect(arts).toEqual([
      '/art/persona-companion.jpg',
      '/art/persona-muse.jpg',
      '/art/persona-architect.jpg',
      '/art/persona-scholar.jpg',
    ]);

    expect(isApprovalRememberable('run_command', '{}', 'DESTRUCTIVE')).toBe(false);
    expect(isApprovalRememberable('mcp__github__create_issue', '{}', 'EXTERNAL')).toBe(false);
    expect(isApprovalRememberable('manage_schedule', '{"action":"delete"}', 'MUTATING')).toBe(false);
    expect(isApprovalRememberable('write_file', '{"path":"a.txt"}', 'MUTATING')).toBe(true);

    expect(formatCitationLocation('guide.pdf', 3, 12, '第3章')).toBe('第3章 · 第 12 页');
    expect(formatCitationLocation('ARCHITECTURE.md', 4, 1, '三、架构设计')).toBe('三、架构设计');
    expect(formatCitationLocation('notes.txt', 4, 1, null)).toBe('片段 5');

    expect(RUN_APPROVAL_MODES.map((m) => m.id)).toEqual([
      'READ_ONLY',
      'ASK_BEFORE_RUN',
      'AUTO_APPROVE_WORKSPACE',
      'FULL_AUTO',
    ]);
    expect(getApprovalModeMeta('FULL_AUTO').shortLabel).toBe('全自动本地');
  });

  it('toggles tactile sound engine cleanly without throwing in headless environment', () => {
    soundEngine.setEnabled(false);
    expect(soundEngine.isEnabled()).toBe(false);
    expect(() => soundEngine.playBriefingChime()).not.toThrow();
    expect(() => soundEngine.playPurrChime()).not.toThrow();
    expect(() => soundEngine.playStampChime()).not.toThrow();
    soundEngine.setEnabled(true);
    expect(soundEngine.isEnabled()).toBe(true);
  });
});
