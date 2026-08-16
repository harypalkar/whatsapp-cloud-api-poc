import { Component, OnInit, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { DemoApiService } from '../../core/services/demo-api.service';
import { ApiService } from '../../core/services/api.service';
import { unwrapPage, formatNum } from '../../core/utils/page.util';

@Component({
  selector: 'wf-campaigns',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './campaigns.component.html',
  styleUrl: './campaigns.component.scss',
})
export class CampaignsComponent implements OnInit {
  loading = signal(true);
  campaigns = signal<any[]>([]);
  summary = signal<any>(null);

  constructor(private demo: DemoApiService, private api: ApiService) {}

  ngOnInit() {
    this.demo.campaigns().subscribe({
      next: (data) => {
        this.campaigns.set(unwrapPage(data).content);
        this.loading.set(false);
      },
      error: () => this.loading.set(false),
    });
    this.api.get<any>('/v1/campaigns/analytics/summary').subscribe({
      next: (r) => this.summary.set(r.data),
      error: () => this.summary.set(null),
    });
  }

  badgeClass(status: string): string {
    const s = (status || '').toUpperCase();
    if (s === 'COMPLETED' || s === 'RUNNING') return 'ok';
    if (s === 'SCHEDULED' || s === 'DRAFT' || s === 'APPROVED') return 'warn';
    if (s === 'PAUSED' || s === 'CANCELLED' || s === 'FAILED') return 'danger';
    return 'neutral';
  }

  fmt = formatNum;

  fmtDate(value?: string | null): string {
    if (!value) return '—';
    const d = new Date(value);
    return Number.isNaN(d.getTime()) ? '—' : d.toLocaleString();
  }
}
