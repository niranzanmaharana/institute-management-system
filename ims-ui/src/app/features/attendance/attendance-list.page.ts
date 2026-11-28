import { Component, HostListener, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { UiCard } from '../../shared/ui-card';
import { UiButton } from '../../shared/ui-button';
import { UiDatepicker } from '../../shared/ui-datepicker';
import { EmptyState } from '../../shared/empty-state';
import { LoadingState } from '../../shared/loading-state';
import { ErrorState } from '../../shared/error-state';
import { BadgeTone } from '../../shared/status-badge';
import { ToastService } from '../../shared/toast.service';
import { httpErrorMessage, httpLoadError } from '../../core/http-error';
import { AuthService } from '../../core/auth.service';
import { AcademicService, Batch } from '../academic/academic.service';
import {
  AttendanceService,
  MonthCell,
  MonthDayColumn,
  MonthMatrix,
  MonthStudentRow,
} from './attendance.service';

type CellKey = string;

interface CellMenuState {
  studentId: number;
  date: string;
  top: number;
  left: number;
}

@Component({
  selector: 'app-attendance-list-page',
  imports: [
    FormsModule,
    RouterLink,
    UiCard,
    UiButton,
    UiDatepicker,
    EmptyState,
    LoadingState,
    ErrorState,
  ],
  templateUrl: './attendance-list.page.html',
  styleUrl: './attendance-list.page.scss',
})
export class AttendanceListPage implements OnInit {
  private readonly attendanceApi = inject(AttendanceService);
  private readonly academicApi = inject(AcademicService);
  private readonly auth = inject(AuthService);
  private readonly toasts = inject(ToastService);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly busy = signal(false);
  readonly batches = signal<Batch[]>([]);
  readonly batchId = signal('');
  readonly year = signal(new Date().getFullYear());
  readonly month = signal(new Date().getMonth() + 1);
  readonly focusDate = signal(new Date().toISOString().slice(0, 10));
  readonly matrix = signal<MonthMatrix | null>(null);
  readonly cellByKey = signal<Record<CellKey, MonthCell>>({});
  readonly cellMenu = signal<CellMenuState | null>(null);
  readonly dayMenuDate = signal<string | null>(null);

  readonly statusOptions = [
    { value: 'PRESENT', label: 'Present', letter: 'P' },
    { value: 'ABSENT', label: 'Absent', letter: 'A' },
    { value: 'LATE', label: 'Late', letter: 'L' },
    { value: 'EXCUSED', label: 'Excused', letter: 'E' },
  ] as const;

  get canMark(): boolean {
    return this.auth.hasPermission('attendance:mark');
  }

  get canUnlock(): boolean {
    return this.auth.hasPermission('attendance:unlock');
  }

  get monthLabel(): string {
    return new Date(this.year(), this.month() - 1, 1).toLocaleString(undefined, {
      month: 'long',
      year: 'numeric',
    });
  }

  ngOnInit(): void {
    this.academicApi.listBatches().subscribe({
      next: (rows) => {
        this.batches.set(rows);
        if (rows.length > 0 && !this.batchId()) {
          this.batchId.set(String(rows[0].id));
          this.reload();
        } else {
          this.loading.set(false);
        }
      },
      error: () => {
        this.batches.set([]);
        this.loading.set(false);
      },
    });
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    this.closeMenus();
  }

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent): void {
    const target = event.target as HTMLElement | null;
    if (target?.closest('.day-menu, .day-meta__more, .cell-menu, .cell-btn')) {
      return;
    }
    this.closeMenus();
  }

  statusTone(status: string | null | undefined): BadgeTone {
    switch (status) {
      case 'LOCKED':
        return 'success';
      case 'SUBMITTED':
        return 'info';
      case 'DRAFT':
        return 'warning';
      default:
        return 'neutral';
    }
  }

  dayInitial(date: string): string {
    const day = new Date(`${date}T12:00:00`).getDay();
    return ['S', 'M', 'T', 'W', 'T', 'F', 'S'][day] ?? '';
  }

  dayNumber(date: string): number {
    return Number(date.slice(8, 10));
  }

  cellKey(studentId: number, date: string): CellKey {
    return `${studentId}|${date}`;
  }

  cellFor(studentId: number, date: string): MonthCell | undefined {
    return this.cellByKey()[this.cellKey(studentId, date)];
  }

  statusLetter(status: string | null | undefined): string {
    switch (status) {
      case 'PRESENT':
        return 'P';
      case 'ABSENT':
        return 'A';
      case 'LATE':
        return 'L';
      case 'EXCUSED':
        return 'E';
      default:
        return '';
    }
  }

  isFocusDay(date: string): boolean {
    return this.focusDate() === date;
  }

  focusDayColumn(): MonthDayColumn | null {
    const matrix = this.matrix();
    if (!matrix) {
      return null;
    }
    return matrix.days.find((d) => d.date === this.focusDate()) ?? null;
  }

  canEditCell(day: MonthDayColumn, cell: MonthCell | undefined): boolean {
    return this.canMark && day.editable && !!cell?.eligible;
  }

  canEditFocusCell(cell: MonthCell | undefined): boolean {
    const day = this.focusDayColumn();
    return !!day && this.canEditCell(day, cell);
  }

  shiftFocusDay(delta: number): void {
    const current = this.focusDate();
    if (!current) {
      return;
    }
    const d = new Date(`${current}T12:00:00`);
    d.setDate(d.getDate() + delta);
    const next = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    const newYear = d.getFullYear();
    const newMonth = d.getMonth() + 1;
    this.closeMenus();
    if (newYear !== this.year() || newMonth !== this.month()) {
      this.year.set(newYear);
      this.month.set(newMonth);
      this.focusDate.set(next);
      this.reload();
      return;
    }
    this.setFocusDate(next);
  }

  openFocusCellMenu(event: MouseEvent, student: MonthStudentRow): void {
    const day = this.focusDayColumn();
    if (!day) {
      return;
    }
    this.openCellMenu(event, student, day);
  }

  runFocusLifecycle(action: 'submit' | 'lock' | 'unlock'): void {
    const day = this.focusDayColumn();
    if (!day) {
      return;
    }
    if (action === 'submit') {
      this.submitDay(day);
    } else if (action === 'lock') {
      this.lockDay(day);
    } else {
      this.unlockDay(day);
    }
  }

  onBatchChange(value: string): void {
    this.batchId.set(value);
    this.closeMenus();
    this.reload();
  }

  shiftMonth(delta: number): void {
    const d = new Date(this.year(), this.month() - 1 + delta, 1);
    this.year.set(d.getFullYear());
    this.month.set(d.getMonth() + 1);
    this.closeMenus();
    this.reload();
  }

  setFocusDate(date: string): void {
    this.focusDate.set(date);
    this.dayMenuDate.set(null);
  }

  onMobileDateChange(date: string): void {
    if (!date) {
      return;
    }
    const d = new Date(`${date}T12:00:00`);
    const newYear = d.getFullYear();
    const newMonth = d.getMonth() + 1;
    this.closeMenus();
    this.focusDate.set(date);
    if (newYear !== this.year() || newMonth !== this.month()) {
      this.year.set(newYear);
      this.month.set(newMonth);
      this.reload();
    }
  }

  reload(): void {
    const batchId = Number(this.batchId());
    if (!Number.isFinite(batchId) || batchId <= 0) {
      this.matrix.set(null);
      this.cellByKey.set({});
      this.loading.set(false);
      this.error.set(null);
      return;
    }
    this.loading.set(true);
    this.error.set(null);
    this.attendanceApi.getMonthMatrix(batchId, this.year(), this.month()).subscribe({
      next: (matrix) => {
        this.applyMatrix(matrix);
        this.loading.set(false);
      },
      error: (err) => {
        this.error.set(httpLoadError(err, 'attendance month'));
        this.matrix.set(null);
        this.cellByKey.set({});
        this.loading.set(false);
      },
    });
  }

  openCellMenu(event: MouseEvent, student: MonthStudentRow, day: MonthDayColumn): void {
    event.preventDefault();
    event.stopPropagation();
    const cell = this.cellFor(student.studentId, day.date);
    if (!this.canEditCell(day, cell)) {
      return;
    }
    this.setFocusDate(day.date);
    this.dayMenuDate.set(null);
    const rect = (event.currentTarget as HTMLElement).getBoundingClientRect();
    const menuWidth = 160;
    const left = Math.min(rect.left, window.innerWidth - menuWidth - 8);
    const top = Math.min(rect.bottom + 4, window.innerHeight - 220);
    this.cellMenu.set({
      studentId: student.studentId,
      date: day.date,
      top,
      left: Math.max(8, left),
    });
  }

  chooseStatus(status: string): void {
    const menu = this.cellMenu();
    if (!menu || this.busy()) {
      return;
    }
    this.saveMarks(menu.date, [{ studentId: menu.studentId, status }]);
    this.cellMenu.set(null);
  }

  clearStatus(): void {
    this.chooseStatus('CLEAR');
  }

  markAll(status: 'PRESENT' | 'ABSENT' | 'EXCUSED'): void {
    const matrix = this.matrix();
    const date = this.focusDate();
    if (!matrix || !date || this.busy()) {
      return;
    }
    const day = matrix.days.find((d) => d.date === date);
    if (!day || !day.editable || !this.canMark) {
      this.toasts.danger('That day is not editable.');
      return;
    }
    const records = matrix.students
      .map((student) => this.cellFor(student.studentId, date))
      .filter((cell): cell is MonthCell => !!cell && cell.eligible)
      .map((cell) => ({ studentId: cell.studentId, status }));
    if (records.length === 0) {
      this.toasts.danger('No eligible students for that day.');
      return;
    }
    this.saveMarks(date, records);
  }

  toggleDayMenu(date: string, event: MouseEvent): void {
    event.stopPropagation();
    this.setFocusDate(date);
    this.cellMenu.set(null);
    this.dayMenuDate.update((current) => (current === date ? null : date));
  }

  submitDay(day: MonthDayColumn): void {
    if (!day.sessionId || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.attendanceApi.submit(day.sessionId).subscribe({
      next: () => {
        this.busy.set(false);
        this.dayMenuDate.set(null);
        this.toasts.success('Session submitted.');
        this.reload();
      },
      error: (err) => {
        this.busy.set(false);
        this.toasts.danger(httpErrorMessage(err, 'Could not submit session.'));
      },
    });
  }

  lockDay(day: MonthDayColumn): void {
    if (!day.sessionId || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.attendanceApi.lock(day.sessionId).subscribe({
      next: () => {
        this.busy.set(false);
        this.dayMenuDate.set(null);
        this.toasts.success('Session locked.');
        this.reload();
      },
      error: (err) => {
        this.busy.set(false);
        this.toasts.danger(httpErrorMessage(err, 'Could not lock session.'));
      },
    });
  }

  unlockDay(day: MonthDayColumn): void {
    if (!day.sessionId || this.busy() || !this.canUnlock) {
      return;
    }
    const reason = window.prompt('Unlock reason (min 5 characters)');
    if (!reason || reason.trim().length < 5) {
      this.toasts.danger('Unlock reason must be at least 5 characters.');
      return;
    }
    this.busy.set(true);
    this.attendanceApi.unlock(day.sessionId, reason.trim()).subscribe({
      next: () => {
        this.busy.set(false);
        this.dayMenuDate.set(null);
        this.toasts.success('Session unlocked.');
        this.reload();
      },
      error: (err) => {
        this.busy.set(false);
        this.toasts.danger(httpErrorMessage(err, 'Could not unlock session.'));
      },
    });
  }

  closeMenus(): void {
    this.cellMenu.set(null);
    this.dayMenuDate.set(null);
  }

  private saveMarks(
    sessionDate: string,
    records: { studentId: number; status: string }[],
  ): void {
    const batchId = Number(this.batchId());
    if (!Number.isFinite(batchId) || batchId <= 0) {
      return;
    }
    this.busy.set(true);
    this.attendanceApi.upsertMarks(batchId, sessionDate, records).subscribe({
      next: (session) => {
        this.busy.set(false);
        this.patchFromSession(session);
        this.toasts.success('Attendance saved.');
      },
      error: (err) => {
        this.busy.set(false);
        this.toasts.danger(httpErrorMessage(err, 'Could not save attendance.'));
        this.reload();
      },
    });
  }

  private applyMatrix(matrix: MonthMatrix): void {
    this.matrix.set(matrix);
    const map: Record<CellKey, MonthCell> = {};
    for (const cell of matrix.cells) {
      map[this.cellKey(cell.studentId, cell.date)] = cell;
    }
    this.cellByKey.set(map);
    this.ensureFocusDate(matrix);
  }

  private ensureFocusDate(matrix: MonthMatrix): void {
    const current = this.focusDate();
    if (matrix.days.some((d) => d.date === current)) {
      return;
    }
    const today = new Date().toISOString().slice(0, 10);
    if (matrix.days.some((d) => d.date === today)) {
      this.focusDate.set(today);
      return;
    }
    const editable = matrix.days.find((d) => d.editable);
    this.focusDate.set(editable?.date ?? matrix.days[0]?.date ?? current);
  }

  private patchFromSession(session: {
    id: number;
    sessionDate: string;
    status: string;
    records: { studentId: number; status: string | null }[];
  }): void {
    const matrix = this.matrix();
    if (!matrix) {
      this.reload();
      return;
    }
    const days = matrix.days.map((day) =>
      day.date === session.sessionDate
        ? {
            ...day,
            sessionId: session.id,
            sessionStatus: session.status,
            editable: session.status !== 'LOCKED' && !this.isFuture(day.date),
          }
        : day,
    );
    const map = { ...this.cellByKey() };
    const byStudent = new Map(session.records.map((r) => [r.studentId, r.status]));
    for (const student of matrix.students) {
      const key = this.cellKey(student.studentId, session.sessionDate);
      const prev = map[key];
      if (!prev && !byStudent.has(student.studentId)) {
        continue;
      }
      map[key] = {
        studentId: student.studentId,
        date: session.sessionDate,
        status: byStudent.has(student.studentId)
          ? (byStudent.get(student.studentId) ?? null)
          : (prev?.status ?? null),
        eligible: prev?.eligible ?? true,
      };
    }
    this.cellByKey.set(map);
    this.matrix.set({ ...matrix, days });
  }

  isFuture(date: string): boolean {
    const today = new Date().toISOString().slice(0, 10);
    return date > today;
  }
}
