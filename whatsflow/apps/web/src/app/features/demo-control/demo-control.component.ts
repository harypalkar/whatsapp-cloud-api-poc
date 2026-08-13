import { Component, OnInit, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { DemoApiService } from '../../core/services/demo-api.service';

@Component({
  selector: 'wf-demo-control',
  standalone: true,
  imports: [CommonModule, RouterLink],
  templateUrl: './demo-control.component.html',
  styleUrl: './demo-control.component.scss',
})
export class DemoControlComponent implements OnInit {
  loading = signal(true);
  busy = signal(false);
  data = signal<any>(null);
  last = signal<any>(null);
  error = signal('');

  constructor(private demo: DemoApiService) {}

  ngOnInit() {
    this.refresh();
  }

  refresh() {
    this.loading.set(true);
    this.demo.controlCenter().subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e) => { this.error.set(e?.error?.message || 'Failed to load control center'); this.loading.set(false); },
    });
  }

  sendPromo() {
    this.busy.set(true);
    this.error.set('');
    this.demo.sendPromo().subscribe({
      next: (r) => { this.last.set(r); this.busy.set(false); this.refresh(); },
      error: (e) => { this.error.set(e?.error?.message || 'Send promo failed'); this.busy.set(false); },
    });
  }

  simulateReply() {
    this.busy.set(true);
    this.error.set('');
    this.demo.simulateReply('Interested').subscribe({
      next: (r) => { this.last.set(r); this.busy.set(false); this.refresh(); },
      error: (e) => { this.error.set(e?.error?.message || 'Simulate reply failed'); this.busy.set(false); },
    });
  }
}
