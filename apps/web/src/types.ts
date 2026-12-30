export type EntityType = 'book' | 'volume' | 'chapter' | 'snapshot' | 'setting';

export interface Book {
  id: string;
  title: string;
  author: string;
  intro: string;
  sortOrder: number;
  revision: number;
  createdAt: string;
  updatedAt: string;
  updatedByDeviceId?: string | null;
  deletedAt?: string | null;
  dirty?: number;
  baseRevision?: number;
}

export interface Volume {
  id: string;
  bookId: string;
  title: string;
  sortOrder: number;
  revision: number;
  createdAt: string;
  updatedAt: string;
  updatedByDeviceId?: string | null;
  deletedAt?: string | null;
  dirty?: number;
  baseRevision?: number;
}

export interface Chapter {
  id: string;
  bookId: string;
  volumeId: string | null;
  title: string;
  content: string;
  kind: 'body' | 'outline';
  sortOrder: number;
  wordCount: number;
  revision: number;
  createdAt: string;
  updatedAt: string;
  updatedByDeviceId?: string | null;
  deletedAt?: string | null;
  dirty?: number;
  baseRevision?: number;
}

export type SnapshotReason = 'manual' | 'auto' | 'beforeFormat' | 'beforeRestore' | 'beforeConflictResolve';

export interface Snapshot {
  id: string;
  chapterId: string;
  bookId: string;
  title: string;
  content: string;
  wordCount: number;
  reason: SnapshotReason;
  chapterRevision: number;
  note: string;
  createdAt: string;
  createdByDeviceId?: string | null;
  deletedAt?: string | null;
  dirty?: number;
}

export interface SettingRow {
  key: string;
  valueJson: string;
  revision: number;
  updatedAt: string;
  updatedByDeviceId?: string | null;
  dirty?: number;
  baseRevision?: number;
}

export interface Conflict {
  id: string;
  entityType: 'chapter' | 'book' | 'volume' | 'setting';
  entityId: string;
  bookId: string;
  chapterId?: string | null;
  copyChapterId?: string | null;
  reason: string;
  deviceId: string;
  deviceName: string;
  baseRevision: number;
  serverRevision: number;
  createdAt: string;
  resolvedAt?: string | null;
  resolution?: 'keep_both' | 'use_copy' | 'keep_server' | null;
  resolvedByDeviceId?: string | null;
}

export interface OutboxEntry {
  clientMutationId: string;
  entityType: EntityType;
  entityId: string;
  action: 'upsert' | 'delete';
  payload: Record<string, unknown>;
  baseRevision: number;
  createdAt: string;
}

export interface AppSettings {
  'editor.theme': 'day' | 'night' | 'eye';
  'editor.fontFamily': 'sans' | 'serif' | 'mono';
  'editor.fontSize': number;
  'editor.lineHeight': number;
  'editor.paragraphSpacing': number;
  'editor.firstLineIndent': boolean;
  'editor.pageWidth': 'narrow' | 'normal' | 'wide';
  'shortcut.punctuation': string[];
  'shortcut.names': string[];
  'shortcut.visible': boolean;
  'shortcut.keymap': { save: string; find: string; format: string; undo: string; redo: string };
  'stats.dailyGoal': number;
  'export.template': 'default' | 'qimao';
  'theme.plugin': string;
  'export.options': {
    includeOutline: boolean;
    includeBookHeader: boolean;
    includeVolumeTitles: boolean;
    includeChapterTitles: boolean;
  };
}
