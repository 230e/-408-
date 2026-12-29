class ApiError(Exception):
    """业务错误，响应体与 Java 侧一致：{code, message, traceId}。"""

    def __init__(self, code: int, message: str, http_status: int = 400):
        super().__init__(message)
        self.code = code
        self.message = message
        self.http_status = http_status
