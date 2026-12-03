import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import {
  AcmCertificate,
  ActuatorHealth,
  AcmCertificateRequest,
  AlbIngressConfigRequest,
  AlbIngressState,
  ContainerImage,
  EksCluster,
  EnvironmentInfo,
  HelmValuesInspect,
  ImageRollbackRequest,
  PipelineStatus,
  PortalConfig,
  RegisterRepoPayload,
  RegisteredRepository,
  RollbackResult,
  ServiceDashboard,
} from './models';

@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);
  private readonly base = '/api';

  config(): Observable<PortalConfig> {
    return this.http.get<PortalConfig>(`${this.base}/portal/config`);
  }

  environments(): Observable<EnvironmentInfo[]> {
    return this.http.get<EnvironmentInfo[]>(`${this.base}/environments`);
  }

  services(environment: string): Observable<ServiceDashboard[]> {
    return this.http.get<ServiceDashboard[]>(`${this.base}/services`, { params: this.env(environment) });
  }

  service(serviceName: string, environment: string): Observable<ServiceDashboard> {
    return this.http.get<ServiceDashboard>(`${this.base}/services/${serviceName}`, {
      params: this.env(environment),
    });
  }

  images(serviceName: string, environment: string): Observable<ContainerImage[]> {
    return this.http.get<ContainerImage[]>(`${this.base}/services/${serviceName}/images`, {
      params: this.env(environment),
    });
  }

  health(serviceName: string, environment: string, healthPath?: string): Observable<ActuatorHealth> {
    let params = this.env(environment);
    if (healthPath) {
      params = params.set('healthPath', healthPath);
    }
    return this.http.get<ActuatorHealth>(`${this.base}/services/${serviceName}/health`, { params });
  }

  rollback(payload: ImageRollbackRequest): Observable<RollbackResult> {
    return this.http.post<RollbackResult>(`${this.base}/services/rollback`, payload);
  }

  repositories(): Observable<RegisteredRepository[]> {
    return this.http.get<RegisteredRepository[]>(`${this.base}/repositories`);
  }

  registerRepository(payload: RegisterRepoPayload): Observable<RegisteredRepository> {
    return this.http.post<RegisteredRepository>(`${this.base}/repositories`, payload);
  }

  deleteRepository(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/repositories/${id}`);
  }

  helmValues(serviceName: string, environment: string): Observable<HelmValuesInspect> {
    return this.http.get<HelmValuesInspect>(`${this.base}/repositories/${serviceName}/helm-values`, {
      params: this.env(environment),
    });
  }

  ingresses(environment: string): Observable<AlbIngressState[]> {
    return this.http.get<AlbIngressState[]>(`${this.base}/ingress`, { params: this.env(environment) });
  }

  ingress(serviceName: string, environment: string): Observable<AlbIngressState> {
    return this.http.get<AlbIngressState>(`${this.base}/ingress/${serviceName}`, {
      params: this.env(environment),
    });
  }

  upsertIngress(payload: AlbIngressConfigRequest): Observable<AlbIngressState> {
    return this.http.put<AlbIngressState>(`${this.base}/ingress/${payload.serviceName}`, payload);
  }

  deleteIngress(serviceName: string, environment: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/ingress/${serviceName}`, { params: this.env(environment) });
  }

  certificates(environment: string): Observable<AcmCertificate[]> {
    return this.http.get<AcmCertificate[]>(`${this.base}/certificates`, { params: this.env(environment) });
  }

  requestCertificate(payload: AcmCertificateRequest): Observable<AcmCertificate> {
    return this.http.post<AcmCertificate>(`${this.base}/certificates`, payload);
  }

  clusters(): Observable<EksCluster[]> {
    return this.http.get<EksCluster[]>(`${this.base}/eks/clusters`);
  }

  pipelines(environment: string): Observable<PipelineStatus[]> {
    return this.http.get<PipelineStatus[]>(`${this.base}/pipelines`, { params: this.env(environment) });
  }

  private env(environment: string): HttpParams {
    return new HttpParams().set('environment', environment);
  }
}
