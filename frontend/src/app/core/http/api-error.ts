export interface FieldError {
  field: string;
  reason: string;
}

/** Normalized error thrown by the HTTP layer; mirrors the backend ErrorEnvelope. */
export interface ApiError {
  status: number;
  code: string;
  message: string;
  traceId?: string;
  fieldErrors: FieldError[];
}

export function isApiError(e: unknown): e is ApiError {
  return !!e && typeof e === 'object' && 'code' in e && 'status' in e && 'fieldErrors' in e;
}

const FALLBACK: Record<number, { code: string; message: string }> = {
  0: { code: 'NETWORK_ERROR', message: 'Không kết nối được máy chủ. Vui lòng kiểm tra mạng và thử lại.' },
  401: { code: 'UNAUTHENTICATED', message: 'Phiên đăng nhập đã hết hạn.' },
  403: { code: 'FORBIDDEN', message: 'Bạn không có quyền thực hiện thao tác này.' },
  404: { code: 'NOT_FOUND', message: 'Không tìm thấy dữ liệu.' },
  503: { code: 'DEPENDENCY_UNAVAILABLE', message: 'Hệ thống tạm thời không khả dụng. Vui lòng thử lại sau.' },
};

/** Maps an HttpErrorResponse-like body to ApiError; non-envelope bodies get a safe generic message. */
export function toApiError(status: number, body: unknown): ApiError {
  const b = body && typeof body === 'object' ? (body as Record<string, unknown>) : {};
  if (typeof b['code'] === 'string' && typeof b['message'] === 'string') {
    return {
      status,
      code: b['code'],
      message: b['message'],
      traceId: typeof b['traceId'] === 'string' ? b['traceId'] : undefined,
      fieldErrors: Array.isArray(b['fieldErrors']) ? (b['fieldErrors'] as FieldError[]) : [],
    };
  }
  const fb = FALLBACK[status] ?? { code: 'INTERNAL_ERROR', message: 'Đã xảy ra lỗi. Vui lòng thử lại sau.' };
  return { status, ...fb, fieldErrors: [] };
}

/** User-facing Vietnamese text per known code; falls back to the envelope message. */
export function describeError(e: ApiError): string {
  switch (e.code) {
    case 'ACTIVE_LOAN_EXISTS':
      return 'Bạn đang có một hồ sơ vay chưa hoàn tất. Hãy chờ hồ sơ đó có kết quả hoặc huỷ trước khi gửi hồ sơ mới.';
    case 'IDEMPOTENCY_KEY_REUSED':
      return 'Yêu cầu này đã được gửi với nội dung khác. Vui lòng tải lại biểu mẫu và thử lại.';
    case 'CUSTOMER_INACTIVE':
      return 'Tài khoản của bạn đã bị vô hiệu hoá nên không thể gửi hồ sơ.';
    case 'LOAN_NOT_CANCELLABLE':
      return 'Hồ sơ không thể huỷ ở trạng thái hiện tại.';
    case 'ALREADY_DECIDED':
      return 'Hồ sơ này đã được quyết định bởi người khác.';
    case 'LOAN_NOT_DECIDABLE':
      return 'Hồ sơ không còn ở trạng thái chờ duyệt (đã huỷ, lỗi hoặc chưa sẵn sàng).';
    case 'ROLE_CONFLICT':
      return 'Tài khoản đồng thời có vai trò OFFICER và ADMIN nên không được phép quyết định hồ sơ.';
    case 'SELF_DECISION':
      return 'Bạn không được quyết định hồ sơ của chính mình.';
    case 'DEPENDENCY_UNAVAILABLE':
      return 'Dịch vụ phụ thuộc tạm thời không phản hồi. Vui lòng thử lại sau ít phút.';
    default:
      return e.message;
  }
}
