/**
 * Modelos de Dados do Argos OSINT (argos-osint).
 */
export type OsintDorkPreset = 'reputation' | 'media_kit' | 'press' | 'transmedia' | 'judicial' | 'custom';

export interface OsintDorkRequest {
  query: string;
  preset: OsintDorkPreset;
  max_results?: number;
  custom_dork?: string;
}

export interface OsintWebResult {
  title: string;
  url: string;
  snippet: string;
  preset: string;
  source_engine: string;
}

export interface OsintDorkResponse {
  query: string;
  preset: string;
  dork_used: string;
  total_found: number;
  results: OsintWebResult[];
}

export interface BioResolveRequest {
  url: string;
}

export interface DiscoveredSocialLink {
  platform: string;
  url: string;
  handle: string;
  source: string;
}

export interface WebTrackers {
  google_analytics_ua?: string[];
  google_analytics_ga4?: string[];
  google_tag_manager?: string[];
  facebook_pixel?: string[];
  google_adsense?: string[];
  hotjar?: string[];
}

export interface BioResolveResponse {
  original_url: string;
  final_url?: string;
  title?: string;
  total_socials_found?: number;
  socials: DiscoveredSocialLink[];
  other_links: string[];
  trackers?: WebTrackers;
  status: string;
  error?: string;
}

export interface UsernameScanRequest {
  username: string;
  limit_targets?: number;
  categories?: string[];
}

export interface DiscoveredPlatformAccount {
  platform: string;
  name: string;
  category: string;
  url: string | null;
  exists: boolean;
  status_code: number;
  page_title?: string;
}

export interface UsernameScanResponse {
  username: string;
  total_checked: number;
  total_found: number;
  found: DiscoveredPlatformAccount[];
  all_results: DiscoveredPlatformAccount[];
  error?: string;
}

// ==========================================
// Modelos de Domínio, DNS e Subdomínios (crt.sh)
// ==========================================

export interface SslCertSummary {
  valid: boolean;
  subject?: Record<string, string>;
  issuer?: Record<string, string>;
  valid_from?: string;
  valid_until?: string;
  subject_alt_names: string[];
  error?: string;
}

export interface DomainIntelResponse {
  domain: string;
  dns: {
    A?: string[];
    AAAA?: string[];
    CNAME?: string[];
    MX?: string[];
    NS?: string[];
    TXT?: string[];
    SOA?: string[];
    CAA?: string[];
    email_security?: {
      has_spf?: boolean;
      spf_record?: string | null;
      has_dmarc?: boolean;
      dmarc_record?: string | null;
      dmarc_policy?: string;
      spoofing_risk?: string;
      mail_provider?: string;
      saas_verifications?: string[];
    };
  };
  ssl_certificate: SslCertSummary;
  http_security?: {
    status?: string;
    final_url?: string;
    status_code?: number;
    redirect_chain?: string[];
    security_score?: number;
    security_grade?: string;
    security_headers?: Record<string, boolean>;
    missing_headers?: string[];
    technologies?: string[];
  };
  status: string;
  error?: string;
}

export interface SubdomainEnumResponse {
  domain: string;
  total_unique: number;
  total_returned: number;
  subdomains: string[];
  status: string;
  error?: string;
}

// ==========================================
// Modelos de E-mail Footprint (Holehe-style)
// ==========================================

export interface EmailFootprintResult {
  service: string;
  category: string;
  exists: boolean;
  url?: string | null;
  indicator: string;
}

export interface EmailFootprintResponse {
  email: string;
  email_hash_md5?: string;
  is_disposable?: boolean;
  has_valid_mx?: boolean;
  mail_provider?: string;
  mx_records?: string[];
  email_security?: Record<string, any>;
  total_checked: number;
  total_found: number;
  found: EmailFootprintResult[];
  all_results: EmailFootprintResult[];
  error?: string;
}

// ==========================================
// Modelos de Wayback Machine CDX
// ==========================================

export interface ArchiveSnapshotItem {
  timestamp: string;
  formatted_date: string;
  status_code: string;
  archive_url: string;
}

export interface ArchiveLookupResponse {
  url: string;
  total_snapshots: number;
  first_seen?: string | null;
  last_seen?: string | null;
  snapshots: ArchiveSnapshotItem[];
  error?: string;
}

// ==========================================
// Modelos de Grafo de Vínculos (Entity Link Analysis)
// ==========================================

export interface GraphNode {
  id: string;
  label: string;
  type: 'target' | 'social_account' | 'domain' | 'social_link' | 'mention' | 'email' | 'tracker' | 'company' | 'person' | 'breach' | 'crypto' | 'hash' | 'geo' | 'file';
  category: string;
  degree: number;
  bridge?: boolean;
  pinned?: boolean;
  metadata?: Record<string, any>;
  x?: number;
  y?: number;
  vx?: number;
  vy?: number;
}

export interface GraphEdge {
  source: string;
  target: string;
  relationship: string;
  weight: number;
}

export interface EntityGraphData {
  target: string;
  total_nodes: number;
  total_edges: number;
  stats?: {
    total_nodes: number;
    total_edges: number;
    bridge_nodes?: number;
  };
  nodes: GraphNode[];
  edges: GraphEdge[];
}

// ==========================================
// Modelos de Dossiê e Avaliação de IA
// ==========================================

export interface OsintDossierRequest {
  target: string;
  bio_url?: string;
  include_reputation?: boolean;
  include_press?: boolean;
  include_media_kit?: boolean;
}

export interface OsintDossierResponse {
  target: string;
  bio_intelligence?: BioResolveResponse;
  digital_footprint?: UsernameScanResponse;
  web_mentions: OsintWebResult[];
  total_web_mentions: number;
  entity_graph?: EntityGraphData;
}

export interface ArgosAiAssessmentData {
  executive_summary: string;
  identity_confidence_score: number;
  opsec_risk_level: 'low' | 'medium' | 'high' | 'critical';
  key_findings?: string[];
  exposed_vectors: string[];
  mitigation_actions?: string[];
  tlp_classification: 'TLP:CLEAR' | 'TLP:AMBER' | 'TLP:RED';
  pivot_recommendations: string[];
}

export interface ArgosAiAssessmentResponse {
  assessment: ArgosAiAssessmentData;
  meta: Record<string, any>;
}

// ==========================================
// Modelos de Telefone e Omni-Hunter (Maltego)
// ==========================================

export interface PhoneFootprintResponse {
  raw_input: string;
  e164: string;
  formatted: string;
  country: string;
  country_code: string;
  ddd: string;
  region: string;
  carrier?: string;
  timezones?: string[];
  is_valid?: boolean;
  line_type: string;
  is_mobile: boolean;
  whatsapp_url: string;
  telegram_url: string;
  channels: EmailFootprintResult[];
  web_mentions: OsintWebResult[];
  total_mentions: number;
  error?: string;
}

export type OmniEntityType =
  | 'email'
  | 'phone'
  | 'cnpj'
  | 'cpf'
  | 'ip'
  | 'asn'
  | 'cidr'
  | 'domain'
  | 'url'
  | 'username'
  | 'crypto'
  | 'hash'
  | 'cve'
  | 'coordinates'
  | 'cep'
  | 'mac'
  | 'jwt'
  | 'file'
  | 'bulk'
  | 'entity'
  | 'unknown';

export interface OmniClassification {
  entity_type: OmniEntityType;
  label: string;
  normalized: string;
  transforms: string[];
  [key: string]: any;
}

export interface QsaPartner {
  nome: string;
  qualificacao: string;
  documento_mascarado?: string;
  faixa_etaria?: string;
  data_entrada?: string;
}

export interface CorporateBrResponse {
  status: string;
  source?: string;
  cnpj: string;
  formatted_cnpj: string;
  razao_social?: string;
  nome_fantasia?: string;
  situacao_cadastral?: string;
  data_inicio_atividade?: string;
  cnae_principal?: string;
  natureza_juridica?: string;
  porte?: string;
  capital_social?: number;
  email?: string | null;
  telefones?: string[];
  endereco?: {
    logradouro?: string;
    numero?: string;
    bairro?: string;
    municipio?: string;
    uf?: string;
    cep?: string;
    full_address?: string;
  };
  qsa: QsaPartner[];
  total_socios?: number;
  error?: string;
}

export interface RdapBrResponse {
  status: string;
  domain: string;
  kind?: string;
  handle?: string;
  registrar?: string;
  country?: string;
  owner_name?: string;
  owner_document?: string;
  owner_cnpj_digits?: string;
  owner_email?: string;
  nameservers?: string[];
  statuses?: string[];
  created_at?: string;
  changed_at?: string;
  expires_at?: string;
}

export interface IpGeoIntelResponse {
  status: string;
  ip: string;
  version?: string;
  is_private?: boolean;
  classification?: string;
  reverse_dns?: string | null;
  country?: string;
  country_code?: string;
  region?: string;
  city?: string;
  latitude?: number | null;
  longitude?: number | null;
  timezone?: string;
  asn?: string | null;
  org?: string;
  isp?: string;
  org_domain?: string;
  network_range?: string | null;
  maps_url?: string | null;
  external_links?: Record<string, string>;
}

export interface CryptoIntelResponse {
  status: string;
  blockchain: string;
  address: string;
  balance?: number | null;
  unit?: string;
  tx_count?: number | null;
  is_contract?: boolean;
  total_received_btc?: number;
  total_sent_btc?: number;
  trc20_tokens_count?: number;
  recent_txs?: Array<{ txid: string; confirmed?: boolean; block_time?: number; fee_sats?: number }>;
  external_links?: Record<string, string>;
  warning?: string;
}

export interface HashIntelResponse {
  status: string;
  hash: string;
  algorithm: string;
  verdict: 'MALICIOUS' | 'KNOWN_GOOD' | 'UNKNOWN';
  known_good?: { file_name?: string; product_name?: string; source?: string; trust_score?: number } | null;
  malware_bazaar?: {
    sha256?: string;
    md5?: string;
    file_name?: string;
    file_type?: string;
    signature?: string;
    first_seen?: string;
    delivery_method?: string;
    tags?: string[];
  } | null;
  threatfox_iocs?: Array<{ ioc?: string; threat_type?: string; malware?: string; confidence?: number; tags?: string[] }>;
  external_links?: Record<string, string>;
}

export interface CveIntelResponse {
  status: string;
  cve: string;
  summary?: string;
  cvss_score?: number | null;
  severity?: string;
  cwe?: string;
  published?: string;
  epss_probability_pct?: number | null;
  epss_percentile?: number | null;
  references?: string[];
  external_links?: Record<string, string>;
}

export interface AsnCidrIntelResponse {
  status: string;
  kind: 'asn' | 'cidr';
  resource: string;
  asn_number?: number;
  holder?: string;
  rir_block?: string;
  announced_prefixes?: string[];
  total_prefixes_returned?: number;
  version?: string;
  network_address?: string;
  broadcast_address?: string;
  netmask?: string;
  prefix_length?: number;
  total_addresses?: number;
  is_private?: boolean;
  origin_asns?: string[];
  external_links?: Record<string, string>;
}

export interface GeoIntelResponse {
  status: string;
  kind: 'coordinates' | 'cep';
  source?: string;
  cep?: string;
  latitude?: number | null;
  longitude?: number | null;
  formatted_coords?: string;
  display_name?: string;
  road?: string;
  suburb?: string;
  city?: string;
  state?: string;
  country?: string;
  postcode?: string;
  geoint_links?: Record<string, string>;
}

export interface TechnicalIntelResponse {
  status: string;
  kind: 'mac' | 'jwt' | 'cpf';
  [key: string]: any;
}

export interface ExtractedIocsResult {
  total_entities: number;
  categories_found?: number;
  by_type: Record<string, string[]>;
  flat_list: Array<{ type: string; value: string }>;
}

export interface FileForensicsData {
  filename: string;
  size_bytes: number;
  size_human: string;
  magic: { mime: string; label: string; extension: string; mismatch: boolean };
  hashes: { md5: string; sha1: string; sha256: string; sha512: string };
  entropy: number;
  risk_level: 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';
  warnings: string[];
  details: Record<string, any>;
  extracted_text_preview?: string;
  iocs: ExtractedIocsResult;
}

export interface BulkForensicsData {
  source_label: string;
  chars_analyzed: number;
  lines_analyzed: number;
  iocs: ExtractedIocsResult;
  email_header_forensics?: Record<string, any> | null;
  warnings: string[];
}

export interface ByokKeyItem {
  key_id: string;
  label: string;
  category: string;
  description: string;
  docs_url: string;
  configured: boolean;
  source: 'vault' | 'env' | 'none' | string;
  masked_preview: string;
}

export interface ByokKeysStatusResponse {
  total_supported: number;
  total_configured: number;
  keys: ByokKeyItem[];
}

export interface ArgosCapabilitiesResponse {
  version: string;
  status: string;
  entity_formats_supported: string[];
  file_formats_supported: string[];
  engines: Record<string, boolean>;
  max_upload_mb: number;
  byok_keys?: ByokKeysStatusResponse;
}

export interface IpThreatHost {
  ip: string;
  ports: number[];
  cpes: string[];
  hostnames: string[];
  tags: string[];
  vulns: string[];
}

export interface IpThreatIntelResponse {
  total_ips_scanned: number;
  hosts: IpThreatHost[];
  total_open_ports: number;
  total_vulns: number;
}

export interface StealerExposure {
  computer_name: string;
  operating_system: string;
  date_compromised: string;
  malware_path: string;
  ip?: string;
  total_corporate_services: number;
  total_user_services: number;
}

export interface BreachDetailItem {
  name: string;
  domain?: string;
  industry?: string;
  date?: string;
  records_count?: number;
  data_classes: string[];
  password_risk?: string;
  description?: string;
  source_engine: string;
}

export interface BreachSourceAudit {
  engine: string;
  status: 'hit' | 'clean' | 'checked' | 'unavailable' | string;
  hits: number;
  detail: string;
  proof_url?: string;
  portal_url?: string;
}

export interface DomainStealerIntel {
  total_compromised: number;
  employees_compromised: number;
  users_compromised: number;
  third_parties_compromised: number;
  last_employee_compromised?: string;
  last_user_compromised?: string;
  weak_employee_passwords_pct?: number | null;
  employees_urls: Array<{ url: string; occurrence: number; type: string }>;
  clients_urls: Array<{ url: string; occurrence: number; type: string }>;
  stealer_families: Array<{ family: string; count: number }>;
  third_party_domains: Array<{ domain: string; occurrence: number }>;
  raw_api_proof_url: string;
}

export interface BreachVerificationPortal {
  name: string;
  category: string;
  url: string;
  how_to_use: string;
}

export interface ComboExposureSample {
  identity: string;
  masked_credential: string;
}

export interface ThreatIntelResponse {
  target: string;
  entity_type: string;
  risk_level: 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';
  risk_score?: number;
  stealers_found: number;
  stealers: StealerExposure[];
  domain_stealer_intel?: DomainStealerIntel | null;
  breaches_found: number;
  breaches: string[];
  breach_details?: BreachDetailItem[];
  exposed_data_classes?: string[];
  combo_exposures_count?: number;
  combo_samples?: ComboExposureSample[];
  sources_audited?: BreachSourceAudit[];
  verification_portals?: BreachVerificationPortal[];
}

export interface PwnedPasswordResponse {
  status: 'success' | 'error';
  input_mode?: 'password' | 'sha1_hash';
  sha1_prefix_sent: string;
  sha1_masked?: string;
  is_pwned?: boolean;
  exposures_count?: number;
  risk_level?: 'CRITICAL' | 'HIGH' | 'LOW';
  verdict?: string;
  error?: string;
}

export interface OsintCaseSummary {
  id: string;
  root_query: string;
  entity_type: string;
  title: string;
  pivots_trail: string[];
  total_nodes: number;
  total_edges: number;
  sha256_hash: string;
  analyst_notes?: string | null;
  created_at?: string | null;
  updated_at?: string | null;
}

export interface IdentityDeepIntelligence {
  target: string;
  profiles_extracted: Array<{
    platform: string;
    handle: string;
    display_name?: string;
    avatar_url?: string;
    bio?: string;
    location?: string;
    company?: string;
    website?: string;
    followers?: number | null;
    repos_or_posts?: number | null;
    created_at?: string;
    profile_url: string;
  }>;
  commit_emails: Array<{ email: string; name: string; source: string }>;
  verified_proofs: Array<{ platform: string; identity: string; url: string; source: string }>;
  email_services_checked?: EmailFootprintResult[];
  discovered_pivots: string[];
}

export interface WebAggregationData {
  query: string;
  news_articles: Array<{
    title: string;
    url: string;
    publisher: string;
    published_at: string;
    engine: string;
  }>;
  knowledge_graph?: {
    wikidata_id: string;
    label: string;
    description: string;
    extract: string;
    aliases: string[];
    thumbnail?: string;
    url: string;
  } | null;
  community_discussions: Array<{
    platform: string;
    title: string;
    url: string;
    author: string;
    points_or_stars: number;
    comments: number;
    created_at: string;
  }>;
  academic_works: Array<{
    title: string;
    year?: number;
    citations: number;
    authors: string[];
    institutions: string[];
    doi_or_url: string;
  }>;
  total_aggregated: number;
}

export interface BrazilPublicIntelligence {
  search_term: string;
  gazettes_found: number;
  official_gazettes: Array<{
    territory_name: string;
    state_code: string;
    date: string;
    edition?: string;
    is_extra?: boolean;
    excerpt: string;
    url: string;
  }>;
  parliamentary_records: Array<{
    nome: string;
    partido_uf: string;
    email?: string;
    foto?: string;
    url: string;
  }>;
  federal_sanctions: Array<{
    type: string;
    organ: string;
    start_date: string;
    end_date?: string;
    source: string;
  }>;
  transparencia_key_active: boolean;
  direct_portals: Array<{ name: string; category: string; url: string }>;
}

export interface DeepReconIntelligence {
  target: string;
  urlscan_hits: Array<{
    url: string;
    domain: string;
    ip: string;
    asn?: string;
    asnname?: string;
    server?: string;
    status?: number;
    scanned_at: string;
    screenshot_url?: string;
    report_url?: string;
  }>;
  cohosted_domains: string[];
  web_surface: {
    robots_disallowed?: string[];
    sitemaps?: string[];
    security_txt?: Record<string, string>;
    meta_tags?: Record<string, string>;
    favicon_mmh3?: number | null;
    shodan_favicon_url?: string | null;
  };
  greynoise?: {
    noise: boolean;
    riot: boolean;
    classification: string;
    name?: string;
    last_seen?: string;
    link?: string;
  } | null;
  urlhaus_malware_urls: Array<{
    url: string;
    status: string;
    threat: string;
    tags: string[];
    date_added: string;
  }>;
  otx_pulses_count: number;
  virustotal?: {
    malicious: number;
    suspicious: number;
    harmless: number;
    undetected: number;
    reputation: number;
  } | null;
}

export interface OmniSearchResponse {
  case_id?: string;
  sha256_hash?: string;
  saved_at?: string;
  analyst_notes?: string | null;
  ai_assessment?: ArgosAiAssessmentResponse | null;
  pivots_trail?: string[];
  query: string;
  target: string;
  entity_type: OmniEntityType;
  entity_label: string;
  classification: OmniClassification;
  transforms_executed: string[];
  email_intelligence?: EmailFootprintResponse | null;
  phone_intelligence?: PhoneFootprintResponse | null;
  corporate_intelligence?: CorporateBrResponse | null;
  rdap_intelligence?: RdapBrResponse | null;
  ip_threat_intelligence?: IpThreatIntelResponse | null;
  ip_geo_intelligence?: IpGeoIntelResponse | null;
  threat_intelligence?: ThreatIntelResponse | null;
  crypto_intelligence?: CryptoIntelResponse | null;
  hash_intelligence?: HashIntelResponse | null;
  cve_intelligence?: CveIntelResponse | null;
  asn_cidr_intelligence?: AsnCidrIntelResponse | null;
  geo_intelligence?: GeoIntelResponse | null;
  technical_intelligence?: TechnicalIntelResponse | null;
  file_forensics?: FileForensicsData | null;
  bulk_intelligence?: BulkForensicsData | null;
  digital_footprint?: UsernameScanResponse | null;
  domain_intelligence?: DomainIntelResponse | null;
  subdomains?: SubdomainEnumResponse | null;
  bio_intelligence?: BioResolveResponse | null;
  archive_intelligence?: ArchiveLookupResponse | null;
  identity_deep_intelligence?: IdentityDeepIntelligence | null;
  web_aggregation?: WebAggregationData | null;
  brazil_public_intelligence?: BrazilPublicIntelligence | null;
  deep_recon_intelligence?: DeepReconIntelligence | null;
  web_mentions: OsintWebResult[];
  total_web_mentions: number;
  entity_graph?: EntityGraphData;
}
